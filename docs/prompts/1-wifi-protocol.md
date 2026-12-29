Implement the Android TV Remote protocol v2 client in the :protocol module (plain Kotlin, no Android
imports).

Reference: the Python library tronikos/androidtvremote2 on GitHub (Apache 2.0). Copy its two .proto
files (polo.proto, remotemessage.proto) with their licence header. Where this prompt and the
reference code disagree, the reference code wins; tell me about the difference.

Build:
1. Framing: each message is a protobuf with a varint length prefix.
2. PairingClient, TLS on port 6467 with a client certificate. Flow: pairing request, options,
   configuration, then the secret. The secret is a SHA-256 over the client and server RSA public
   keys and the code shown on the TV. Read the exact byte layout from the reference. The first
   byte of that hash must equal the first two hex characters of the code: check it before sending
   the secret, so a wrong code fails at once with its own error.
3. RemoteClient, TLS on port 6466 with the same client certificate. Handles configure and
   set-active, answers every ping with a pong, sends keys with SHORT, START_LONG and END_LONG, sends
   text through IME batch edit using the counters the TV sent, and exposes the TV's power state,
   volume and "text field focused" as a StateFlow.
4. The server certificate seen at pairing is returned to the caller; RemoteClient takes it and
   rejects any other.
5. Sockets and the key pair come in through constructor parameters, so Android can pass a keystore
   key and a Wi-Fi-bound socket later. Take a connected plain socket and layer TLS on it with
   SSLSocketFactory.createSocket(socket, host, port, true). Client auth goes through a KeyManager
   built from the passed key and certificate.
6. Every step reports to a logger interface passed in by the caller: connect, TLS handshake result,
   each message type sent and received, each error with its cause. No key material and no pairing
   code in the log. I test by hand at the end, and this log is how I will report failures.

Do not write tests. Because nothing here runs before my hand test, open the reference's pairing and
remote source files and compare your message order, field numbers and the pairing-secret byte layout
against them line by line. List every place you checked and anything you were unsure about.

Done when scripts/check.sh exits 0. Show me the last 20 lines of its output.
