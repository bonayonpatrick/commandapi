# CommandAPI Android

An Android app that runs a small TCP server on the phone (port 8080). Send it a one-line JSON command to
take a photo, record video or audio, play audio, use the torch, or read the battery and volume.

Android 4.4+, no dependencies.

## Start

1. Open the project in Android Studio and run it on the phone.
2. Open **CommandAPI** and allow Camera and Microphone (plus Notifications on Android 13+). The blank screen is normal.
3. The notification **Command server running** means the server is on.

There is no stop button (use *Settings > Apps > CommandAPI > Force stop*) and no autostart (open the app again after a reboot).

## Connect

The server listens on every network interface of the phone, port **8080**. The notification lists the phone's addresses,
for example `tun0=10.8.0.2, wlan0=192.168.1.50 | port 8080`. Use the one on the same network as your computer
(`wlan0` is Wi-Fi, `tun0` is a VPN).

Send **one JSON line ending with a newline**. The phone replies with one JSON object and closes the connection. Quick test:

```bash
echo '{"command":"battery_info"}' | nc PHONE_IP 8080
```

## Commands

| command | example | in the reply |
|---|---|---|
| `camera` | `{"command":"camera","face":"back","flash":false,"exposure":0}` | `filename` |
| `camera_get_exposure` | `{"command":"camera_get_exposure","face":"back"}` | `message` |
| `torch` | `{"command":"torch","state":true}` | |
| `video_record` | `{"command":"video_record","duration":10,"face":"back","flash":false}` | `filename` |
| `audio_record` | `{"command":"audio_record","duration":10}` | `filename` |
| `audio_play` | `{"command":"audio_play","filename":"hello.mp3"}` then the raw audio bytes | |
| `request_file` | `{"command":"request_file","filename":"camera.jpg"}` | the file itself, not JSON (see Files) |
| `battery_info` | `{"command":"battery_info"}` | `message` |
| `volume_get` | `{"command":"volume_get"}` | `message` |
| `volume_set` | `{"command":"volume_set","percent":50}` or `{"command":"volume_set","level":10}` | `message` |

- `face` is `"back"` (default) or `"front"`. `flash` and `exposure` are optional.
- `camera_get_exposure` returns the range accepted by `exposure` in `camera`: `{"min":-12,"max":12,"step":0.1666}`. `step` is the EV size of one unit.
  It switches the torch off, because it shares the camera.
- `duration` is in seconds (1 - 300). The reply arrives after the recording ends, so use a client timeout longer than that.
- `torch`: `success` is `false` if the phone has no torch, or if you switch it off when it was not on.
  A `camera` or `video_record` command switches the torch off, because they share the camera.
- `audio_play`: `filename` is required. Send the audio right after the JSON line, then close your sending side to end the upload (max 32 MB).
  The audio is saved under that name in the phone's cache folder and played.
- `request_file` downloads a file the phone saved (see Files).
- `volume_set` takes `percent` (0 - 100) or `level` (the phone's own steps).
- Requests are handled one at a time. A client that stays silent for 15 seconds is dropped, and so is one that stops reading a download.

## Reply

Every command except `request_file` gets one JSON object back. It has no trailing newline, so read until the phone closes the connection.

```json
{"success":true,"command":"camera","filename":"camera.jpg","filesize":48213}
```

- `success`: `true` if the command worked.
- `command`: the command you sent.
- `filename`: for `camera`, `video_record` and `audio_record`, the file that was saved on the phone. Download it with `request_file` (see Files).
- `filesize`: for the same three commands, the size of the saved file in bytes.
- `message`: the details for `battery_info`, `camera_get_exposure`, `volume_get` and `volume_set`, or the error text when a command fails.

More examples:

```json
{"success":true,"command":"torch"}
{"success":false,"command":"camera"}
{"success":false,"command":"audio_play","message":"No value for filename"}
{"success":false,"command":"does_not_exist"}
{"success":true,"command":"volume_set","message":{"stream":"music","requested":10,"applied":10,"actual":10,"max":15,"percent":66.66666666666667,"success":true}}
{"success":true,"command":"battery_info","message":{"level":87,"levelRaw":87,"scale":100,"status":"CHARGING","statusCode":2,"charging":true,"plugged":{"usb":false,"ac":true,"wireless":false},"health":"GOOD","healthCode":2,"temperatureC":29.5,"temperatureRaw":295,"voltageMv":4120,"currentRaw":512000,"currentMa":512,"technology":"Li-ion","present":true}}
```

For `volume_set` and `volume_get`, `success` inside `message` is `false` (with an `error` text) when Android did not apply the volume.
In `battery_info`, `currentMa` is the battery current in milliamps and `currentRaw` is the phone's own number. Both are `null` if the
phone does not report it, and some brands flip the sign.

The phone sends **no reply at all** (it just closes the connection) if the request is not valid JSON, has no `command`,
is longer than 4096 bytes or takes more than 10 seconds to arrive, has a wrong `token`, or is a `request_file` without a `filename`.

## Files

`camera`, `video_record` and `audio_record` do not send the file back. They save it in the app's private cache folder on the phone
as `camera.jpg`, `video.mp4` and `recording.m4a`, and each new one replaces the previous one. Android can also clear that folder
when storage runs low.

Use `request_file` to download one. Its reply is **not JSON**:

- The phone first sends **one status byte**: `0x01` if the file was found, `0x00` if it was not found (or is a folder, or the name is not a plain file name such as `camera.jpg`).
- After `0x01` the **raw file bytes** follow, then the phone closes the connection. There is no length, so read until it closes.
- The file stays on the phone. Other requests wait while a big file downloads.

```bash
echo '{"command":"request_file","filename":"camera.jpg"}' | nc PHONE_IP 8080 | tail -c +2 > photo.jpg
```

`tail -c +2` drops the status byte. The Python example below checks it instead.

## Python

```python
import json, socket

PHONE, PORT, TOKEN = "192.168.1.50", 8080, ""   # TOKEN must match AUTH_TOKEN (empty = none)

def send(command, payload=b"", timeout=30, **fields):
    """Send one command and return the phone's JSON reply as a dict (None if the phone sent no reply)."""
    if TOKEN:
        fields["token"] = TOKEN
    request = json.dumps({"command": command, **fields}).encode() + b"\n"
    with socket.create_connection((PHONE, PORT), timeout=timeout) as s:
        s.sendall(request + payload)
        s.shutdown(socket.SHUT_WR)   # ends an audio_play upload
        chunks = []
        while chunk := s.recv(65536):
            chunks.append(chunk)
    reply = b"".join(chunks)
    return json.loads(reply) if reply else None

def request_file(filename, save_as, timeout=60):
    """Download a file the phone saved. Returns True if it was found."""
    fields = {"command": "request_file", "filename": filename}
    if TOKEN:
        fields["token"] = TOKEN
    with socket.create_connection((PHONE, PORT), timeout=timeout) as s:
        s.sendall(json.dumps(fields).encode() + b"\n")
        s.shutdown(socket.SHUT_WR)
        if s.recv(1) != b"\x01":   # b"\x00" = not found, b"" = the phone refused the request
            return False
        with open(save_as, "wb") as f:
            while chunk := s.recv(65536):
                f.write(chunk)
    return True

print(send("camera", face="back"))                    # {'success': True, 'command': 'camera', 'filename': 'camera.jpg'}
request_file("camera.jpg", "photo.jpg")               # copy the photo to your computer
print(send("video_record", timeout=30, duration=10))  # the reply comes after the 10 seconds
request_file("video.mp4", "clip.mp4")
send("audio_play", payload=open("hello.mp3", "rb").read(), filename="hello.mp3")
print(send("battery_info")["message"]["level"])
send("volume_set", percent=50)
```

## Settings

In `app/src/main/java/com/example/commandapi/Config.java`:

- `USE_SOCKET_IO`: the default of the **Socket.IO** button on the app's main screen, used until the button is first pressed. `false` (default) runs the local TCP server below. `true` instead connects out to a Socket.IO relay
  (the server URL field on the main screen; `SOCKET_IO_ADDRESS` in `Config.java` is only the default until you save one) and answers commands addressed to this device's id — useful when the phone has no address
  others can reach, e.g. behind carrier-grade NAT. Both transports run the same commands and share the same fixes;
  only how a command reaches the phone differs. The button switches transport at once, without restarting the app, and is remembered across restarts. `AUTH_TOKEN` below is not checked on the Socket.IO path.
- `PORT`: `8080` (TCP transport only).
- `AUTH_TOKEN`: set a secret and send `"token":"..."` with every command. Empty means no protection. (TCP transport only.)
- `KEEP_CPU_AWAKE`: the default of the **Keep CPU awake** button on the app's main screen, used until the button is first pressed.
  OFF lets the CPU sleep when idle to save battery, but with the screen off the phone may answer late or not at all. Turn it ON if the
  phone must always answer. The button takes effect at once, without restarting the server, and is remembered across restarts.
- `TORCH_TIMEOUT_MS`: the torch switches itself off after this long (10 minutes). `0` means never.
- `MAX_RECORD_SECONDS`: `300`.
- `PREVIEW_SETTLE_MS`: `500`. Raise it if photos come out dark.

## Security

The server listens on every interface (Wi-Fi, VPN, mobile data, hotspot). Unless you set `AUTH_TOKEN`, anyone who can reach the phone
can use its camera and microphone, and download the photos, videos and recordings it saved. The connection is plain TCP (the token is not encrypted either), so use a trusted network or a VPN.
Keep the notification visible, and only record people who know about it.
