Make the remote usable from a locked phone, folded or unfolded.

1. A Quick Settings tile. Its click starts RemoteActivity through a PendingIntent. The tile shows
   active while the service runs.
2. RemoteActivity sets showWhenLocked and turnScreenOn. It never shows pairing or settings without
   an unlock.
3. An ongoing notification from RemoteService on a low-importance channel, public visibility, with
   three actions: OK, Back, Power. Each action is a broadcast PendingIntent handled by the service.
   A tap while disconnected connects first, then sends the key. Tapping the notification body opens
   RemoteActivity.
4. Ask for POST_NOTIFICATIONS once, from the unlocked app, with one line saying what it is for. The
   app must work fully if the answer is no.
5. If the user swipes the notification away, the service keeps running until its idle timeout and
   does not repost.
6. Fold and unfold while the remote is open: the connection, the mode and any typed text survive.
   Check that nothing in the manifest restricts resizing or orientation.

7. Tile clicks, notification actions and keyguard requests each write a line to the app's log
   screen.

Do not write tests; I test by hand after all the code is written.

Done when scripts/check.sh exits 0. Show me the last 20 lines of its output.
