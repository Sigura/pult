Connect the app to a real TV over Wi-Fi using the :protocol module. Read :protocol's public API
first and reuse it; do not copy protocol code into :app.

1. WifiTransport implements Transport on top of PairingClient and RemoteClient.
2. Client key: an RSA 2048 key in Android Keystore, created once. It must NOT require user
   authentication or an unlocked device, because the remote runs on the lock screen. Use the
   self-signed certificate the keystore creates with it. Purpose SIGN, digests NONE and SHA-256,
   signature paddings PKCS1 and PSS (TLS 1.3 signs with RSA-PSS), encryption padding PKCS1. I
   confirm it in my hand test; the log must show the TLS version and cipher of each handshake.
3. Saved TVs in DataStore, any number of them. Each has an id, a name, an optional Wi-Fi endpoint
   (host, port, pinned server certificate) and an optional Bluetooth address (filled in by a later
   session; leave the field in the model). Also store the id of the current TV.
4. A "TVs" screen. It lists saved TVs and TVs found by NsdManager for _androidtvremote2._tcp, merged
   by host so a saved TV is not shown twice. Discovery runs only while this screen is visible. Each
   row shows the name and a Wi-Fi badge: connected, paired, "found, tap to pair" or "not found". The
   last row is "enter IP address". A saved TV can be renamed or removed.
5. Pairing: tapping a found TV starts pairing and shows a six-character code field. The sixth
   character submits. A wrong code shows a clear error and lets me retry without starting over. The
   TVs screen calls requestDismissKeyguard before it opens.
5a. The remote screen shows the current TV's name at the top. Tapping it lists saved TVs; choosing
   one disconnects from the old TV and connects to the new one. With no saved TV, the app opens on
   the TVs screen.
6. Open sockets on the Wi-Fi Network object from ConnectivityManager, so mobile data is never used.
   A network callback marks Wi-Fi unavailable when it drops.
7. Reconnect with backoff: 1, 2, 4 seconds, then every 10. Disconnect when the service stops.
8. The keyboard chip is enabled when the TV reports a focused text field. Text goes through
   sendText. Without a focused field, letters and digits go as single key codes.
9. The power button shows the TV's reported state. For power-on, send the wake key on the normal
   connection. Add an optional MAC address field in settings; if filled, also send a Wake-on-LAN
   packet.

10. Pass the app's logger into :protocol so every connection step and error lands on the log screen.
   The Wake-on-LAN packet is 6 bytes of 0xFF, then the MAC 16 times, sent by UDP broadcast to port
   9.

Do not write tests; I test by hand after all the code is written.

Done when scripts/check.sh exits 0. Show me the last 20 lines of its output.
