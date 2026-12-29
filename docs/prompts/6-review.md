Review this repo against the device checklist in CHECKLIST.md. Do not change code in this session. I
have not run the app yet; this review is the last step before I test by hand.

For each checklist row, find the code that makes it work and say one of: covered (file and line),
partly covered (what is missing), not covered.

Then look for these specific problems and report each as yes or no with the file and line:
- a keystore key that requires user authentication or an unlocked device
- a socket opened without the Wi-Fi Network
- mDNS discovery that keeps running when the device list is not visible
- a notification action that starts an activity instead of sending a broadcast
- pairing or settings reachable from the lock screen without requestDismissKeyguard
- a HID key press with no release report
- the service still running, or a connection still open, more than 5 minutes after the last key
- an empty catch block or a swallowed exception on a connection path

- a connection step or error path that writes nothing to the log screen

Also compare :protocol with the reference library (tronikos/androidtvremote2) once more: message
order, field numbers, pairing-secret byte layout. Report every difference.

Run scripts/check.sh and show the last 20 lines.

The checklist is CHECKLIST.md in the repo root; copy it there from the plan folder if it is missing.
