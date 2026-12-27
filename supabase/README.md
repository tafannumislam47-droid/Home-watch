# Supabase setup foundation

This folder contains the initial database schema for Home Watch's future
cross-network pairing and WebRTC signalling.

1. Create a Supabase project on the Free plan.
2. Open **SQL Editor** and run `migrations/001_watch_signalling.sql`.
3. Keep the project URL and publishable/anon key private to your own setup.
   Never put the `service_role` key in Android code or GitHub.
4. The schema intentionally has Row Level Security enabled and no public
   table policies. It is not yet callable by the Android app; secure RPC
   functions and Android WebRTC integration must be implemented and tested
   before remote viewing can work.

## Privacy and safety requirements

- The camera phone owner must explicitly tap **Start sharing** each session.
- Show a persistent, obvious sharing indicator and a **Stop sharing** action.
- Pairing codes and session tokens must be high entropy, short-lived, and
  validated server-side. Do not rely on a QR code as authentication by itself.
- Do not enable background/hidden camera activation or permission bypass.
- WebRTC media should be peer-to-peer where possible. Some network
  configurations require a TURN relay, which may have separate costs.
