I tested the app by hand on the phone and the TV. Below are the checklist rows that failed, each
with what I saw and the lines from the app's log screen.

For each failed row:
1. Name the cause, with file and line, and say whether the log proves it or you are inferring it.
2. If the log does not show enough to decide, do not guess a fix. Add the missing log lines and tell
   me exactly what to retry and what to copy back.
3. Otherwise fix the cause, not the symptom, and keep the change small.

Do not touch code for rows that passed. Do not write tests.

Done when scripts/check.sh exits 0. Then list which rows I should retest, in order.

Phone: Galaxy Z Fold 7, Android 16. TV device: <box make and model>.

Failed rows:
<row number, what happened, log lines>
