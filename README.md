# CommandAPI

An Android app that runs a small TCP server on the phone (port 8080). Send it a one-line JSON command to
take a photo, record video or audio, play audio, use the torch, or read the battery and volume.

Android 4.4+, no dependencies.

## Start

1. Open the project in Android Studio and run it on the phone.
2. Open **CommandAPI** and allow Camera and Microphone (plus Notifications on Android 13+). The blank screen is normal.
3. The notification **Camera server running** means the server is on.

There is no stop button (use *Settings > Apps > CommandAPI > Force stop*) and no autostart (open the app again after a reboot).
If the server dies while the screen is off, turn off battery optimization for the app.

## Connect

Use the same Wi-Fi or VPN as the phone, port **8080**. The phone address is in the notification
(or *Settings > About phone > Status*).

Send **one JSON line ending with a newline**. The phone replies and closes the connection. Quick test:

```bash
echo '{"command":"battery_info"}' | nc PHONE_IP 8080
```

## Commands

| command | example | reply |
|---|---|---|
| `camera` | `{"command":"camera","face":"back","flash":false,"exposure":0}` | JPEG |
| `torch` | `{"command":"torch","state":true}` | none |
| `video_record` | `{"command":"video_record","duration":10,"face":"back","flash":false}` | MP4 |
| `audio_record` | `{"command":"audio_record","duration":10}` | M4A |
| `audio_play` | `{"command":"audio_play"}` then the raw audio bytes | none |
| `battery_info` | `{"command":"battery_info"}` | JSON |
| `volume_get` | `{"command":"volume_get"}` | JSON |
| `volume_set` | `{"command":"volume_set","percent":50}` or `{"command":"volume_set","level":10}` | JSON |

- `face` is `"back"` (default) or `"front"`. `flash` and `exposure` are optional.
- `duration` is in seconds (max 300). The reply arrives after the recording ends, so use a client timeout longer than that.
- `audio_play`: send the audio right after the JSON line, then close your sending side to end the upload (max 32 MB).
- A `camera` or `video_record` command switches the torch off, because they share the camera.
- Requests are handled one at a time.
- An empty reply means it failed. `battery_info`, `volume_get` and `volume_set` return `{"success":false,"error":"..."}` instead.

## Python

```python
import json, socket

PHONE, PORT, TOKEN = "192.168.1.50", 8080, ""   # TOKEN must match AUTH_TOKEN (empty = none)

def send(command, payload=b"", timeout=30, **fields):
    if TOKEN:
        fields["token"] = TOKEN
    request = json.dumps({"command": command, **fields}).encode() + b"\n"
    with socket.create_connection((PHONE, PORT), timeout=timeout) as s:
        s.sendall(request + payload)
        s.shutdown(socket.SHUT_WR)   # ends an audio_play upload
        chunks = []
        while chunk := s.recv(65536):
            chunks.append(chunk)
        return b"".join(chunks)

open("photo.jpg", "wb").write(send("camera", face="back"))
open("clip.mp4", "wb").write(send("video_record", timeout=30, duration=10))
send("audio_play", payload=open("hello.mp3", "rb").read())
print(json.loads(send("battery_info")))
```

## Settings

In `app/src/main/java/com/example/commandapi/Config.java`:

- `PORT`: `8080`.
- `AUTH_TOKEN`: set a secret and send `"token":"..."` with every command. Empty means no protection.
- `MAX_RECORD_SECONDS`: `300`.
- `PREVIEW_SETTLE_MS`: `500`. Raise it if photos come out dark.

## Security

Unless you set `AUTH_TOKEN`, anyone on the network can use the camera and microphone. The connection is plain TCP
(the token is not encrypted either), so use a trusted network or a VPN. Keep the notification visible, and only
record people who know about it.