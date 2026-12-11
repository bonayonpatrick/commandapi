package com.example.commandapi;

import android.os.Build;
import android.util.Log;

import org.conscrypt.Conscrypt;

import java.security.KeyManagementException;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.Provider;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

import okhttp3.ConnectionSpec;
import okhttp3.OkHttpClient;
import okhttp3.TlsVersion;

/**
 * Android's built-in TLS stack has no AES-GCM cipher suite support at all before Lollipop
 * (API 21) -- that's a platform limitation, not a configuration one, so forcing TLS 1.1/1.2 on
 * and widening the OkHttp ConnectionSpec can't fix a server that only offers GCM/ECDHE-GCM
 * suites: there's genuinely no cipher in common with the OS stack ("sslv3 alert handshake
 * failure"). The fix is to stop using the OS stack on those devices and install Google's
 * standalone Conscrypt library instead, which bundles its own BoringSSL (GCM included) and
 * behaves the same on every API level. This only runs below API 21: devices on 21+ already
 * have full GCM support in their system stack and this class returns their builder untouched.
 */
final class TlsCompat {

    private static final String TAG = "TlsCompat";

    private TlsCompat() { }

    /**
     * On API < 21 only: builds an SSLContext from the bundled Conscrypt provider (not the
     * OS's own TLS stack) and applies it, plus a TLS 1.0-1.2 ConnectionSpec, to the builder.
     * On API 21+ the builder is returned untouched, so newer devices' connection behavior
     * doesn't change at all.
     */
    static OkHttpClient.Builder apply(OkHttpClient.Builder builder) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) return builder;
        try {
            Provider conscrypt = Conscrypt.newProvider();

            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init((KeyStore) null);
            TrustManager[] trustManagers = tmf.getTrustManagers();
            if (trustManagers.length != 1 || !(trustManagers[0] instanceof X509TrustManager)) {
                throw new IllegalStateException("Unexpected default trust managers: " + Arrays.toString(trustManagers));
            }
            X509TrustManager trustManager = (X509TrustManager) trustManagers[0];

            // "TLS" resolved from the Conscrypt provider directly, so this context's engine is
            // Conscrypt's own BoringSSL, not the device OS's limited implementation.
            SSLContext sslContext = SSLContext.getInstance("TLS", conscrypt);
            sslContext.init(null, trustManagers, new SecureRandom());

            builder.sslSocketFactory(new EnabledProtocolsSocketFactory(sslContext.getSocketFactory()), trustManager);

            ConnectionSpec spec = new ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
                    .tlsVersions(TlsVersion.TLS_1_2, TlsVersion.TLS_1_1, TlsVersion.TLS_1_0)
                    .build();
            builder.connectionSpecs(Arrays.asList(spec, ConnectionSpec.CLEARTEXT));
        } catch (NoSuchAlgorithmException | KeyStoreException | KeyManagementException | IllegalStateException e) {
            // If the bundled provider can't be set up for some reason, fall back to the
            // platform defaults rather than crashing the session.
            Log.w(TAG, "Could not install Conscrypt TLS compat layer, using platform defaults", e);
        }
        return builder;
    }

    /** Forces TLS 1.1/1.2 on for every socket this factory creates, even if a given socket defaults them off. */
    private static final class EnabledProtocolsSocketFactory extends DelegatingSocketFactory {
        private static final String[] ENABLED_PROTOCOLS = {"TLSv1.2", "TLSv1.1", "TLSv1"};

        EnabledProtocolsSocketFactory(javax.net.ssl.SSLSocketFactory delegate) {
            super(delegate);
        }

        @Override
        protected java.net.Socket configure(java.net.Socket socket) {
            if (socket instanceof SSLSocket) {
                ((SSLSocket) socket).setEnabledProtocols(ENABLED_PROTOCOLS);
            }
            return socket;
        }
    }
}
