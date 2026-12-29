Build the app skeleton in :app. No real TV connection yet.

1. A Transport interface: connect, disconnect, sendKey, sendText, movePointer, and a StateFlow of
   its status (unavailable with a reason, available, connecting, connected).
2. FakeTransport that logs calls and can be switched between statuses. Use it in Compose previews.
3. RemoteState: one data class with the status of each transport, the chosen mode (simple, keyboard,
   mouse), and the TV's power state.
4. A pure function enabledModes(state) that returns, for each mode, either the transport that will
   serve it or a one-line reason it is off. Wi-Fi serves simple and keyboard. Bluetooth serves all
   three. Prefer Wi-Fi when both work.
5. RemoteService, a foreground service of type connectedDevice with the Android 14 permission and
   manifest entries. That type also needs one qualifying permission: declare CHANGE_NETWORK_STATE
   (a normal permission, no prompt), so the service starts before any Bluetooth permission is
   granted. It owns the transports and publishes RemoteState. The activity starts it in
   onStart. It stops itself after 5 minutes with no key sent.
6. RemoteScreen in Compose: D-pad with OK in the middle, Back, Home, volume up and down, mute,
   power. A row of mode chips at the top; a disabled chip shows its reason below the row. Each key
   gives a haptic tick. Holding a direction repeats. The phone's volume rocker sends volume keys
   while the screen is open.
7. One layout that adapts to window size with Jetpack WindowManager size classes: the D-pad stays
   thumb-sized on the cover screen and does not stretch on the inner screen. No orientation lock.
   Screen state lives in a ViewModel.
8. The last mode is saved in DataStore and restored on launch. The app opens straight to the remote
   screen.
9. A log screen, reached from settings: the last 200 events (connection steps, errors with their
   cause, keys sent), newest first, with a "copy all" button. Transports and the service write to it
   through one logger. No key material and no pairing codes in it.

Do not write tests; I test by hand after all the code is written.

Done when scripts/check.sh exits 0. Show me the last 20 lines of its output.
