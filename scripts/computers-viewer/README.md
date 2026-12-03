# Computers desktop viewer

The native app owns account credentials, the Computer inventory, chat selection, Run placement and desktop navigation. A packaged web page renders the GAIA web app's React Computers desktop viewer and passes its desktop requests to native, authenticated HTTP and WebSocket traffic. Neither surface receives the GAIA access token. The HTTPS VP8 and LiveKit video providers use the same control path, and the backend chooses between them for the selected profile.

The generated assets live in `app/src/main/assets/computer-viewer`. The app packages `index.html`, `theme.css`, `viewer.css`, `viewer.js` and the generated license notices. Keep the wrapper and generated assets at the same GAIA Framework revision as the Windows client.

## Rebuilding the assets

Build the GAIA Framework frontend Dockerfile's `builder` target from the Framework revision you are targeting. In a disposable container from that image, mount this directory at `/viewer` and `app/src/main/assets/computer-viewer` at `/output`, then run:

```sh
cp /viewer/build.ts /app/build-computers-viewer.mts
node /app/build-computers-viewer.mts
```

After rebuilding, sign in to a development server and check, over both HTTPS and WebRTC profiles at 30 fps and at 60 fps where supported, that you can select and wake a Computer, see retained files, take control, use pointer and keyboard input, hand control back and sign out, and that one account can't see another's Computer.

## Bridge behavior

The Android bridge transfers a `MessagePort` to the packaged page at a fixed origin. When the screen leaves the foreground, it closes the stream and socket and clears the surface. The Android bundle requests software decoding for the HTTPS VP8 player because the emulator's default WebView decoder rejected valid frames. The LiveKit player keeps its WebRTC media path. The Computers screen is under **More**.
