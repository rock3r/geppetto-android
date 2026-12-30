# Geppetto Helper for Mac: design

Status: built and used from a phone with one Mac. The Mac app is in `mac-helper/` and the Android
client in `app/src/main/kotlin/dev/sebastiano/geppetto/app/helper/`. Installing and updating the
helper from the phone was added on 2026-12-24.

The Geppetto Helper is an optional, small Mac app. It gives Geppetto the facts and actions that
the screen-sharing protocol does not offer: the Mac's keyboard shortcuts, which text field has
focus, the Mac's desktops and displays. Geppetto must work fully without it. With it, some
features work better, and a few become possible at all.

## Why a helper

The screen-sharing protocol carries the picture, sound, input, the clipboard and file transfer.
It has no way to read a Mac's settings or to ask what is on the screen. Three needs from
[INTERACTION.md](INTERACTION.md) depend on that:

| Need | Without the helper | With the helper |
|---|---|---|
| Mac shortcuts | SSH with a password (often refused, as on Coso), the user's own edits, or the macOS defaults | Read from the Mac's settings at each session |
| Open the phone's keyboard when a text field gets focus | Not possible; the user taps the Keyboard button | The helper reports focus changes, and Geppetto opens or closes the keyboard |
| Manage desktops (Spaces) | Only "left", "right" and "desktop N" shortcuts, if they are turned on | The Shortcuts sheet lists them and marks the current one. Adding and removing is not possible (see [Message details](#message-details)) |
| Choose which displays to show | Not known which displays exist | The helper lists them |

The helper does not replace the protocol for clipboard or files. It is a fallback there only if
the protocol's own messages turn out not to work in High Performance mode.

## What the helper does, and what it never does

The helper answers a fixed list of requests (see [Messages](#messages)). Nothing else.

It never:

- runs a command or a script that Geppetto sends. The one program it accepts is a newer version of
  itself, from a paired phone, with the same developer's signature (see [Updates](#updates)),
- reads or sends files, except through a file request that the user starts on the phone,
- sends keys or clicks to the Mac (Geppetto does that over the screen-sharing session),
- accepts a connection from a device that is not paired.

## Install and first run

Getting the helper onto the Mac can use the session. Starting it cannot: the protocol has no way
to run a program, and Geppetto will not type commands into Terminal, because those keys go to
whatever window has focus at that moment.

The Android app carries the helper: a zipped, signed and notarized copy with the same version. A
local build of the app has one only if `mac-helper/install.sh` made `mac-helper/build/Geppetto-Helper.zip`
first. Without one, Geppetto offers nothing.

1. If no helper answers in the first seconds of a session, Geppetto offers it once, in a card over
   the Mac's picture. The user can say "Not now" (until the next session) or "Don't ask again" (for
   this Mac). Geppetto also stops offering it once this phone has connected to a helper on that Mac.
   The helper's sheet always has a button for it.
2. If the user accepts, Geppetto copies `Geppetto Helper.app` to the Mac's Applications folder with
   the protocol's file transfer. If the Mac refuses, because the account may not write there, Geppetto
   copies the zipped app to Downloads instead.
3. The user opens the app on the Mac, through the session. The file transfer cannot open it. The helper is signed with Developer
   ID and notarized, so Gatekeeper shows only the normal "downloaded from the internet" question.
4. The helper makes sure that it runs as `/Applications/Geppetto Helper.app`:
   - macOS can run a downloaded app from a hidden read-only folder. If the same build is in
     Applications, the helper removes the "downloaded" mark from it and starts it from there.
   - If the name was taken, the Mac saved the copy as "Geppetto Helper 2.app". That copy replaces the
     other helper without a question, and then moves itself to the Trash.
   - From any other folder, such as Downloads, it asks to move, or to replace the installed one.

   It never replaces a newer helper, or another app with the same name. It also adds itself as a login item
   (`SMAppService`), so it starts with the user's session. The settings window has an "Open at
   login" switch. If the user switched the item off in System Settings, only the user can switch it on
   again there, so the window says that and has a button that opens the page.
5. The helper asks for the Accessibility permission the first time a phone asks for focus events
   (`focus.watch`), not at first start. Only focus reporting needs it. The other features work
   without it. The helper shows its own small window, which says why and lists the steps. macOS
   cannot be relied on to ask: since macOS 27.3 its own message may not appear at all (seen on macOS
   27.3 in the clean run on 2026-12-24). The window's button makes the request, so that macOS lists the
   helper under "Recently Requested", and opens the right page of System Settings. The window
   closes when the permission is there. "Not Now" stops the helper from asking again. While
   the permission is missing, the menu has "Allow Accessibility…" and the settings window "Allow…".

   Since macOS 27.3 the user can allow all apps or only some. The helper asks for all apps, with
   `kAXTrustedCheckTargetAllApplications`. If the user allows only some, focus reporting should work
   in those apps only. That case has not been tested.
6. Pairing starts by itself each time the user opens the helper and no phone is paired yet (next
   section). It does not when macOS opens the helper at login. Geppetto's card then asks for
   the code.

## Updates

The helper's `hello` says its version. If the copy inside the Android app is newer, Geppetto offers
the update once per session. After the user accepts, a paired helper replaces itself:

1. Geppetto sends the zipped app over the encrypted helper connection, in pieces (`update.begin`,
   `update.data`), with its size and SHA-256.
2. On `update.install` the helper unpacks it and checks three things: the code signature is intact,
   it is a Developer ID signature of the same app from the same team as the running helper, and the
   version is higher. If a check fails, nothing changes and Geppetto shows why.
3. The helper replaces its own app and starts the new version. Pairings and permissions stay,
   because the signature is from the same developer.

A helper that is signed ad hoc, or that the user may not replace, does not offer the feature
`update`. Neither does a helper from before this feature. Geppetto then copies the new version to the
Mac as in a first install, and the user opens it there.

There is no other update path. The helper never contacts the internet, so it needs no update feed.

## Discovery and pairing

- The helper runs per user session, as a login item, with a small menu bar icon. One Mac can
  run several helpers at once if several users are signed in.
- It advertises itself with Bonjour as `_geppetto-helper._tcp`. The record names the Mac (its
  computer name) and the signed-in user's short name, so Geppetto can pick the helper of the user
  whose screen it shows.
- Pairing uses a six-digit code. The user chooses "Pair a Phone…" in the helper's menu. The helper
  then shows a fresh random code in the menu and next to its menu bar icon, for five minutes. The
  phone reads it from the picture of the session (see [Asking for a code](#asking-for-a-code)), or the
  user types it on the phone. Both sides use the code in SRP-6a,
  a password-authenticated key exchange (see [Pairing](#pairing)). Each side then stores the other's
  long-term public key.
- A wrong code fails. The helper allows three tries per pairing window. After the third wrong code,
  or after five minutes, or after one phone pairs, the window closes, and the user must choose
  "Pair a Phone…" again. Only one phone can pair at a time. A pairing that is under way when the window
  closes fails.
- The pairing window also shows a QR code. Scanning it in Geppetto ("Add a Mac", then "Scan a code")
  saves the Mac and pairs the phone in one step. The QR code holds this JSON:

  | Key | Value |
  |---|---|
  | `geppetto` | `1`, the version of this format |
  | `name`, `user`, `model` | The Mac's name, the account's short name, and a model such as `Mac13,1` |
  | `id` | The helper's ID, from its long-term key |
  | `code` | The six digits that the window shows. They work as long as the window is open. |
  | `addresses` | Up to six `{"address", "vpn"}`: at most three on a VPN, the rest on the local network |

  It holds no password. The phone treats it as untrusted, because anyone can print such a code. It accepts
  only IP addresses. It pairs only with a helper that has the ID in the code and passes the same SRP
  exchange as for a typed code. A Mac that was added this way must sign in with SRP, so a false code cannot
  make the phone send the password to another computer. If no address answers, the phone saves the Mac
  without pairing and says so. If the phone already knows a Mac with this ID, the code changes nothing until
  the helper has proved that it has the key.
- After pairing, every connection runs an authenticated key exchange with both stored keys, and
  then encrypts every frame (see [Encryption](#encryption)). No certificate authority is involved.
- The settings window (menu › Settings…) lists the paired phones and can remove any of them. It also
  shows the helper's version. Geppetto's Mac settings can
  remove the pairing from the phone's side.
- If the helper says that it does not know the phone, Geppetto offers to pair again but keeps the old
  pairing. That answer comes before any proof, so another computer could have sent it.

## Other networks

Bonjour stays on the local network, so it does not find the helper over a VPN such as Tailscale.
Since version 0.2.0, Geppetto also asks the address that the session uses.

- The helper listens on the first free TCP port of 43788, 43789, 43790 and 43791. There are four
  because each signed-in user runs a helper. The VPN and the Mac's firewall must let them through.
- The phone asks all four ports, every 3 seconds for the first 2 minutes and then every 10 seconds:
  `{"type":"who","version":1,"user":…}`, with the user name of the session.
- The helper answers `{"type":"helper","version":1,"id":…,"pairing":…,"sameUser":…,"codeRequests":…}` and closes the
  connection. `pairing` says whether the pairing window is open. `sameUser` says whether the helper
  runs for that user, by any name that macOS knows the account by. The answer holds no names, and does not
  say when the name is another user's, because anyone who can reach the port can ask.
- The answer is not proof of anything. Pairing and the key exchange work as on the local network, and
  prove who is there.
- When the pairing window opens, the phone offers to pair by itself. If the helper runs without a code and
  is not paired, the phone says so once in each session, with the two ways to get a code. "Pair with the helper" in
  the helper's sheet looks at once, and says what to check if nothing answers.

## Asking for a code

In a session, pairing takes one tap. Geppetto asks the Mac to show the code and reads it from the picture. The
camera cannot help there, because the Mac's own screen is dark. This needs version 0.3.0 of the app and of the helper.

1. The helper's answer to `who` says `codeRequests: true` if it takes requests.
2. If the phone is not paired, and the helper runs for the user of the session, Geppetto shows a Pair button.
   When the user taps it, Geppetto copies a small file
   to `~/Library/Application Support/Geppetto Helper/Requests`. It uses the file copy of the Screen Sharing
   session. The file holds `{"type":"show-code","version":1}`.
3. The helper watches that folder. It removes the file, opens the pairing window and shows the code. If the
   window is already open, the code stays the same.
4. For at most 6 seconds, Geppetto looks for the window's QR code in the picture of the session. It accepts only
   a code with the ID of the helper that answered, and then pairs with its six digits, as if the user had typed
   them. Geppetto never looks for codes at another time, and the picture stays on the phone.
5. If it finds no code, or pairing fails, the user types the six digits.

Geppetto offers this by itself once in each session. "Don't ask again" on the card turns that off for that Mac.
Anything on the Mac's screen can show a QR code, such as a web page. A false one cannot pair the phone, because
the exchange (see [Pairing](#pairing)) works only if the helper has the same six digits.

Why a file, and not a message to the helper's port: anyone who can reach the port could send the message. They
could open windows on the Mac's screen, and get three new tries at the code each time. Only someone who can use
the account can write to this folder, and that person could also open the helper. The helper takes only small
regular files, never follows links, and drops requests from before it started.

## The Mac's other addresses

A Mac that was added at home opens over a VPN with the same tap. The helper tells the phone the Mac's
addresses, and Geppetto tries them when the usual one does not answer. This needs version 0.3.0 of the
app and of the helper, and one session at home with the helper connected.

How the phone learns them:

- After it connects, Geppetto asks for `addresses.list`. The helper lists the IPv4 addresses of its
  network ports, and the IPv4 and IPv6 addresses of its VPNs. It leaves out the networks of virtual
  machines, and addresses that only work on one link.
- Geppetto saves the list with the Mac only if the address of this session is in it. Two Macs can have
  the same name, so the name alone is not enough.
- If the user changes the Mac's address or port, Geppetto forgets the list.

How a session uses them:

1. The usual address gets one second alone. At home, no other address is tried.
2. Then Geppetto asks the other addresses for the paired helper, all at the same time. The first one that
   works wins, and the usual address can still win.
3. If nothing works within 10 seconds, Geppetto tries the usual address in the normal way. That can take
   30 seconds, because a sleeping Mac needs time to wake.

An address can belong to another computer on another network. Three checks protect the password:

- The helper at the address must have the key that this phone paired with.
- The helper must say that its Mac has this address now. The key alone also passes through a computer
  that forwards the connection to the real Mac.
- Geppetto accepts only the login that proves the Mac knows the password and never reveals it (SRP, with
  an encrypted session). It also does not read the shortcuts over SSH there.

The user can also type a VPN address for a saved Mac. This works without the helper. Such an
address only has to answer. The third check above still protects the password.

The address must belong to a network interface on the Mac. Tailscale in userspace networking mode
(`tailscaled --tun=userspace-networking`) has none, and sessions over it fail. Signing in works, because
that Tailscale passes the connection on inside the Mac. But it then holds UDP ports 5900 and 5901 on
`127.0.0.1`, which macOS needs for sound and picture. macOS logs "Bind error. Error Address already in
use", and Geppetto says that the Mac could not start sound and picture. Seen on macOS 27.3.1. A Mac that
runs two copies of Tailscale has two addresses: use the one of the normal app.

Limits:

- For addresses from the helper, the Mac must be on, and the user signed in, because the helper runs in the user's session.
- If another computer answers at the usual address on the network where the phone is, Geppetto tries
  that one. The other addresses are not used then.

The Mac list says "Over VPN" when the phone uses a VPN and the Mac answers at a VPN address: the helper at
an address that it told, or Screen Sharing at the address that the user typed.
The list asks every 15 seconds while it shows. This is only a hint, and the checks above still run.

## Connection

- Geppetto connects to the helper when a session starts, and closes the connection when the session
  ends. A session never waits for the helper.
- The helper listens as long as it runs, also when no phone is paired. Otherwise the phone could not tell a Mac
  without the helper from a helper that waits. Before version 0.3.0 it listened only while a phone was paired or
  the pairing window was open.
- Messages are JSON objects, one per frame, each frame prefixed with its length (32-bit, big
  endian). JSON keeps both sides easy to debug. The volume is small. A frame holds at most 1 MiB,
  including the 16-byte tag of an encrypted frame. Binary values are standard Base64 text.
- The first message from each side is `hello`, with the protocol version and the features it
  supports. Each side uses only the features both support, so the two apps can be updated
  separately.

## Messages

Requests from Geppetto, and the helper's answers:

| Request | Answer | Permission needed |
|---|---|---|
| `shortcuts.get` | The `AppleSymbolicHotKeys` entries, as in `com.apple.symbolichotkeys` | None |
| `focus.watch` / `focus.unwatch` | Starts or stops `focus` events | Accessibility |
| `displays.list` | Each display: ID, name, size in points and pixels, whether it is built in, main, or a screen-sharing virtual display | None |
| `addresses.list` | The addresses that reach this Mac, and which are for a VPN | None |
| `account.check` | Whether the helper runs for the account that the session signed in to. A High Performance session always shows that account. Geppetto does not use a helper of another user. It then keeps looking for the right one. If the Mac does not know the name, Geppetto uses the helper, but the phone's keyboard may not learn. | None |
| `report.get` | The Mac's side of a problem report: macOS version, displays, which known remote desktop apps run, and the last 20 minutes of the system log of Screen Sharing. The phone asks only when the user makes a report, and shows it before anything is sent. | An administrator account for the log |
| `spaces.list` | The desktops on each display, and which one is showing | None (see risks) |
| `spaces.switch`, `spaces.add`, `spaces.remove` | Version 1 always answers the error `unsupported` (see [Message details](#message-details)) | None |

Events from the helper:

| Event | Meaning |
|---|---|
| `focus` | A text field got or lost focus. For a field, it carries the field's frame in screen points, so Geppetto can keep the field visible above the phone's keyboard. It never carries the field's text. Secure fields (passwords) are reported as focused text fields, with nothing more. |
| `shortcuts.changed` | The user changed a shortcut on the Mac. Geppetto reads them again. |
| `spaces.changed`, `displays.changed` | Desktops or displays changed. |

## Pairing

This section and the next replace the earlier plan for TLS 1.3 with mutual authentication.
Decision, 2026-12-14: TLS with a pre-shared key or with self-signed certificates checked against
stored keys is hard to set up on Android without a third-party library. The scheme below uses only
CryptoKit on the Mac and `java.security` / `javax.crypto` on Android. It is built from standard
parts (SRP-6a, P-256 Diffie-Hellman, HKDF-SHA256, AES-256-GCM). No part is new cryptography.

SRP-6a follows RFC 2945 and RFC 5054, with SHA-256 as the hash H and the 2048-bit group of
RFC 5054 appendix A (generator 2). `PAD(x)` writes x as 256 big-endian bytes. The user name I is
the fixed text `geppetto`, and the password is the six-digit code. The phone is the SRP client and
the helper is the SRP server.

| Value | Definition |
|---|---|
| k | H(N \| PAD(g)) |
| x | H(salt \| H(I \| ":" \| code)) |
| v | g^x mod N |
| A | g^a mod N; a is 32 random bytes |
| B | (k·v + g^b) mod N; b is 32 random bytes |
| u | H(PAD(A) \| PAD(B)); 0 is refused |
| S (phone) | (B − k·g^x)^(a + u·x) mod N |
| S (helper) | (A·v^u)^b mod N |
| K | H(PAD(S)) |
| M1 | H((H(PAD(N)) xor H(PAD(g))) \| H(I) \| salt \| PAD(A) \| PAD(B) \| K) |
| M2 | H(PAD(A) \| M1 \| K) |

The exchange (plain JSON frames until `pair.confirm`):

1. Phone: `{"type":"pair.start","version":1}`.
2. Helper: `{"type":"pair.challenge","salt":…,"B":…}`, with a fresh 16-byte salt. If the pairing
   window is closed: `{"type":"error","code":"pairing-closed",…}`. If another phone is pairing:
   code `busy`.
3. Phone: `{"type":"pair.proof","A":…,"M1":…}`. Each side refuses a public value that is 0 or not
   below N.
4. Helper: if M1 is wrong, `{"type":"error","code":"wrong-code","triesLeft":n}` and it closes the
   connection. Otherwise `{"type":"pair.confirm","M2":…}`. The phone checks M2. A wrong M2 means the
   other side did not know the code, and the phone stops.
5. Both sides derive the pairing keys:
   `HKDF-SHA256(ikm = K, salt = H("geppetto-helper/1 pairing" | PAD(A) | PAD(B) | salt),
   info = "geppetto-helper/1 pairing keys", 64 bytes)`. The first 32 bytes encrypt phone-to-helper
   frames, the last 32 bytes encrypt helper-to-phone frames.
6. Phone, encrypted: `{"type":"pair.identity","publicKey":…,"name":"Pixel 9"}`, with its long-term
   P-256 public key (X9.63 form, 65 bytes).
7. Helper, encrypted: `{"type":"pair.identity","publicKey":…,"helperId":…,"computer":…,"user":…}`.
   Then it closes the connection. The phone reconnects for a session.

An ID is the first 16 bytes of the SHA-256 of a public key, written as hex. The Bonjour record's `id`
is the helper's ID.

Why this is safe enough with six digits: an attacker on the network gets one guess per try, and
cannot test guesses offline from what it sees, because SRP does not leak the code to a passive or an
active attacker. Three tries per window give a chance of 3 in 1,000,000 for each window the user
opens. A known weakness: an attacker can use up the three tries on purpose, so that the user must
open the window again. That is an annoyance, not a break.

Opening the app again while it runs (from Finder, Spotlight or `open`) also starts pairing.
The code then shows in a small window as well as next to the icon. This matters on Macs where
a menu bar manager hides the icon, or where the menu bar has no room for it.

## Encryption

A paired connection starts with a key exchange in the style of the Noise "KK" pattern: both sides
already know each other's long-term key.

1. Phone: `{"type":"session.start","version":1,"phoneId":…,"ephemeral":…}`, with a fresh P-256 key.
   If the helper does not know `phoneId`: `{"type":"error","code":"unknown-phone",…}`.
2. Helper: `{"type":"session.accept","ephemeral":…}`, with its own fresh P-256 key.
3. Both sides compute four P-256 Diffie-Hellman results (the shared point's x coordinate, 32 bytes):
   ee (phone ephemeral, helper ephemeral), es (phone ephemeral, helper static), se (phone static,
   helper ephemeral) and ss (phone static, helper static). Then
   `HKDF-SHA256(ikm = ee | es | se | ss, salt = H("geppetto-helper/1 session" | phone static |
   helper static | phone ephemeral | helper ephemeral), info = "geppetto-helper/1 session keys",
   64 bytes)`, split as for pairing.
4. Phone, encrypted: `hello`. Helper, encrypted: `hello`. Only the holder of the phone's private key
   can make keys that open the phone's hello, and only the holder of the helper's private key can
   seal the helper's hello. A frame that fails to open ends the connection without an answer.

Every encrypted frame is AES-256-GCM, with no associated data, and the payload is the ciphertext
followed by the 16-byte tag. The nonce is 4 zero bytes and a 64-bit big-endian counter. Each
direction has its own key and its own counter, which starts at 0 and goes up by one per frame. So a
nonce is never used twice with one key, and a frame that is dropped, repeated or moved fails to open.

Storage. The helper keeps its private key and the paired phones in
`~/Library/Application Support/Geppetto Helper/state.json` (mode 0600, folder 0700). The phone keeps
its private key and the paired helpers in one JSON file that the app should place in
`noBackupFilesDir`. Neither uses the Keychain or the Android Keystore yet; both are possible later
steps.

What this does not protect against:

- Another program that runs as the same user on the Mac can read and change `state.json`. It could add a
  phone of its own.
- A paired phone can use the helper without a Screen Sharing session. It can read what the
  [methods](#message-details) give, which includes the front app and the Mac's Screen Sharing log. A new Mac
  password does not end that. If a phone is lost, remove it in the helper's settings.
- Anyone who can reach the port can see that a helper is there, and its ID. On the local network, Bonjour also
  shows the names of the Mac and the user.

Limits for connections that have not proved who they are: 16 KiB for a message, 30 seconds, and 64 at a time.

Test vectors: `mac-helper/TestVectors/interop.json`. The Swift tests and the Android tests both check
that the same inputs give the same bytes, for SRP, both key schedules and two sealed frames. The SRP
values were also checked with a short Python script using plain integers.

## Message details

Every request is `{"type":"request","id":n,"method":…,"params":{}}`. Every answer is
`{"type":"response","id":n,"result":{…}}` or `{"type":"response","id":n,"error":{"code":…,"message":…}}`.
Events are `{"type":"event","event":…,"data":{…}}`. The helper's `hello` also carries `computer`,
`user`, `helperId`, `helperVersion` and, since 0.3.0, the Mac's `model`, such as `Mac13,1`. Features in version 1: `shortcuts`, `displays`, `spaces`,
`focus`, `events`, `addresses` and `report` (since 0.3.0), `account` (since 0.5.0), and `update` if this copy can replace itself.

| Method | Result |
|---|---|
| `shortcuts.get` | `{"AppleSymbolicHotKeys":{…}}`, the same JSON as `defaults export com.apple.symbolichotkeys - \| plutil -convert json -o - -` |
| `displays.list` | `{"displays":[{"id","name","uuid","frame":{"x","y","width","height"},"pixelWidth","pixelHeight","scale","builtIn","main","virtual","vendor","model"}]}` |
| `spaces.list` | `{"displays":[{"display": display UUID or "Main","current": space id,"spaces":[{"id","uuid","type":"desktop"\|"fullscreen"\|"other","index"}]}]}` |
| `addresses.list` | `{"addresses":[{"address","vpn"}]}`, at most 16, the VPN ones first |
| `account.check` | Takes `{"user"}`. `{"account":"same"}`, `"other"`, or `"unknown"` when the Mac has no account by that name |
| `report.get` | `{"ready":false}` until it is collected; the phone asks again. Then `{"ready":true,"about","log"}`, two texts. The log is about 400 KiB at most. If it is longer, errors and Screen Sharing's own lines are kept first. Without an administrator account the log says why it is missing. |
| `focus.watch` | `{"active":true}`, or `false` while the Accessibility permission is missing. Events start by themselves once it is granted. |
| `focus.unwatch` | `{}` |
| `update.begin` | Params `{"size","sha256"}`, at most 64 MiB. `{}`. Drops an update that was under way. |
| `update.data` | Params `{"offset","data"}`, in order. `{}` |
| `update.install` | `{}`, then the helper starts again and the connection ends. Refused if the zip unpacks to more than 256 MiB or 2000 files, or takes more than 30 seconds. |
| `spaces.switch`, `spaces.add`, `spaces.remove` | Always the error `unsupported` in version 1 |

The `focus` event: `{"focused": takes text,"secure": password field,"role","subrole","frame":{…},"app": bundle ID}`.
The frame and the display frames are in points, in the Mac's global coordinates, with the origin at
the top left of the main display. The helper never reads the element's value.

Error codes: `pairing-closed`, `busy`, `wrong-code`, `unknown-phone`, `malformed`, `version`
(plain text, before encryption); `unsupported`, `unknown-method`, `update-refused`, `failed` (in a response).

How each fact is read, and what is known about it:

| Fact | Source | Checked |
|---|---|---|
| Shortcuts | `CFPreferencesCopyAppValue` on `com.apple.symbolichotkeys` | Read on this Mac through the live test |
| Shortcut changes | No notification exists; the helper compares every 3 seconds while a phone is connected | Not checked by hand |
| Displays | `CGGetActiveDisplayList`, `CGDisplayBounds`, the display mode, `NSScreen` | Read on this Mac (one AirPlay display) |
| `virtual` | A guess: not built in, and vendor 0 or a name with "virtual" or "screen sharing" | Not checked on a High Performance session. Vendor and model are sent so the guess can be fixed. |
| Display changes | `CGDisplayRegisterReconfigurationCallback` | Not checked by hand |
| Desktops | Private `SLSCopyManagedDisplaySpaces` and `SLSMainConnectionID`, loaded with `dlsym` (falls back to the `CGS` names). If missing, `spaces.list` answers `unsupported`. | Read on this Mac (two desktops) |
| Desktop changes | `NSWorkspace.activeSpaceDidChangeNotification`, plus a 3-second comparison for added or removed desktops | Not checked by hand |
| Focus | `AXObserver` on the front app for `kAXFocusedUIElementChangedNotification`, moved on each app switch. The menu bar app also sets `AXManualAccessibility` on the front app, so Electron apps expose their fields. Codex has an Electron of its own that does not know this attribute. Chrome and Firefox do not know it either, and without help they show other apps nothing of their pages. For such apps, and for other browsers made from Chromium, the helper sets `AXEnhancedUserInterface`. It turns that off when no phone watches the focus any more. While it is on, a window manager app can put such a window in a slightly wrong place. Only Codex, Chrome and Firefox were tried. | The request worked in the live test; the reported values were not checked |

Why desktops cannot be switched, added or removed in version 1: macOS has no public API for it.
The private `CGSManagedDisplaySetCurrentSpace` changes the desktop without updating the Dock, which
leaves Mission Control in a broken state. Tools that do it well (for example yabai) inject code into
the Dock, which needs System Integrity Protection turned off. Driving Mission Control through
Accessibility is fragile and slow. Geppetto should switch desktops with the Mac's own shortcuts,
which `shortcuts.get` now tells it.

## Building and releasing

- Language: Swift, with AppKit. It is a menu bar app (`LSUIElement`), with no Dock icon. It is a
  Swift package with no third-party code: `HelperCore` (protocol, crypto, Mac facts) and
  `GeppettoHelper` (the app). `mac-helper/build.sh` builds `build/Geppetto Helper.app` and signs it
  ad hoc. `swift test` runs the tests.
- `GeppettoHelper --headless --state-dir DIR [--port N] [--pair-code 123456]` runs a debug build without the
  menu bar, Bonjour, the login item or the Accessibility prompt, on 127.0.0.1 only. It prints
  `LISTENING <port>` and quits when standard input closes. The Android test `LiveHelperTest` uses it
  when `swift build` has built the helper on the same Mac; it is skipped otherwise. Release builds do not have
  this mode, because another program could use it to reach what the installed helper has permission for.
- Licence: Apache-2.0, like Geppetto. No code from the GPL parts of Marionette.
- It lives in this repository, under `mac-helper/`, so one change can update both sides of a
  message.
- Signing and notarization follow Spectre's setup (`~/src/spectre/docs/NOTARIZATION.md`):
  Developer ID signing with the hardened runtime, `notarytool submit --wait`, then
  `stapler staple`. A GitHub Actions workflow does this for tagged releases. On your own Mac,
  `mac-helper/install.sh` does it with the same two settings as Spectre in
  `~/.gradle/gradle.properties`, then installs it in `/Applications` and starts it. Run it in
  Terminal on that Mac, because the keychain is locked over SSH. `build.sh` alone signs ad hoc.
- Install the helper in `/Applications`, not in `~/Applications`. With Vanilla 3 on macOS 27, the icon
  disappeared from `~/Applications` and stayed after a move to `/Applications` (tested on Coso,
  2026-12-24). We do not know if Vanilla or macOS causes this.
- The bundle ID stays `dev.sebastiano.geppetto.helper` and the Developer ID identity stays the
  same across releases. macOS ties the Accessibility permission to the bundle ID and the
  signature (as Spectre documents for Screen Recording), so changing either makes the user grant
  it again.
- Updates: the menu bar menu checks the project's releases for a newer version and offers it. No
  automatic install in the first version. Not built yet.


Sign the helper with the Developer ID that Spectre uses, which is on Coso. With an ad hoc
signature, the firewall, Little Snitch and the Accessibility permission all see each rebuild as a
new app. With the Developer ID they keep their grants, because the signature then names the
bundle ID and the team. `sign.sh` signs an app that was built elsewhere. Run it in a GUI session
on the Mac that holds the identity: over SSH the keychain is locked (`errSecInternalComponent`).

## Risks and open questions

- **Desktops (Spaces) have no public API.** Listing them works on this Mac with private SkyLight
  functions. Switching, adding and removing are not offered (see [Message details](#message-details)).
  Private functions can break in any macOS update; the helper then answers `unsupported`.
- **Accessibility can be inherited.** A helper started from a terminal or an IDE that has the
  Accessibility permission gets it too. The live test saw `focus.watch` become active this way.
- **Focus reporting coverage.** The Accessibility API reports focus well for AppKit apps. Codex, Chrome and
  Firefox need a switch first (see [Message details](#message-details)), and work with it. Other apps
  can still report it badly or not at all.
- **Several users on one Mac.** Geppetto uses only the helper of the account that the session signed in to, and asks
  each helper with `account.check` (since 0.5.0). This was tested with simulated helpers, not yet on a Mac with two
  users logged in.
- **All four ports taken.** The helper then listens on any free port. Bonjour still finds it on the
  local network, but a phone on another network does not.

## Wiring

Wired on 2026-12-14, through `HelperLink` (one per session, owned by `SessionViewModel`). What the
app does with each call:

- `HelperLink` looks for the helper from the moment Geppetto knows the Mac's address, while the session still
  signs in, until the session ends. It matches by computer name, then by
  the Mac's address. It then asks the helper whether it runs for the account of the session, and does not use it if not.
- An unpaired helper with its pairing window open shows a code field in the helper's sheet, which the Helper button
  in the session's controls opens. The button has a dot when the helper waits for the user.
- When the helper connects or disconnects during a session, a black pill grows out of the camera hole and
  says so for a few seconds (`HelperIsland`). A tap opens the helper's sheet. Geppetto draws the pill
  itself, inside its own window, so it needs no permission.
- Shortcuts from the helper win over SSH and the macOS defaults, and are read again when the Mac
  says they changed.
- A focused text field opens the phone's keyboard. Geppetto closes it again only if Geppetto
  opened it. A zoomed-in picture follows the field. When `secure` is true, or the app is a
  terminal, the keyboard gets plain keys: no corrections, no learning and no dictation.
- The Shortcuts sheet lists the desktops. Tapping one sends its "Switch to Desktop N" shortcut.
- Settings lists paired Macs, with Forget.
- Checked on a Pixel 7 Pro with the menu bar app (2026-12-14): pairing, the shortcuts, the
  desktops and focus events all work.

The calls, for reference. All are in `dev.sebastiano.geppetto.app.helper`.

1. One store for the app, for example in `AppGraph`:
   `HelperPairingStore(File(context.noBackupFilesDir, "helper-pairing.json"))`, and one
   `HelperDiscovery(context)`.
2. Find the helper of a Mac: collect `discovery.found()`, `resolve()` each `FoundHelper`, and pass the
   list to `discovery.pick(resolved, computerName, userName)`. `ResolvedHelper.helperId` tells whether
   it is already paired: `store.helper(resolved.helperId)`.
3. Pair (Mac settings or the session's offer): tell the user to choose "Pair a Phone…" in the
   helper's menu on the Mac, ask for the six digits, then call
   `HelperPairing.pair(resolved.host, resolved.port, code, phoneName = Build.MODEL, store)`.
   Handle `HelperException.WrongCode` (show `triesLeft`; at 0 the user must start again on the Mac),
   `PairingClosed`, `Busy` and `NotAuthenticated`.
4. At session start, for a paired helper: `HelperClient.connect(host, port, pairedHelper, store)` in
   a coroutine that never blocks the session (it gives up after 2 seconds). On `NotPaired`, forget the
   pairing with `store.remove(id)` and offer to pair again. Close the client when the session ends.
5. Shortcuts: `client.shortcuts()` returns a `ShortcutSet`, like `ShortcutReader.read`. Prefer it to
   SSH when a helper is connected. Read again on `HelperEvent.ShortcutsChanged`.
6. Keyboard: call `client.watchFocus()` once. Then, for each `HelperEvent.Focus` from `client.events`:
   open the phone's keyboard when `focus.textInput` is true and close it when false. Turn off
   suggestions when `focus.secure` is true. Use `focus.frame` with `client.displays()` to keep the
   field above the keyboard. If `watchFocus()` returns false, tell the user once that the helper needs
   the Accessibility permission on the Mac.
7. Displays: `client.displays()`, again on `HelperEvent.DisplaysChanged`.
8. Desktops: `client.spaces()` for the list and the current desktop, again on
   `HelperEvent.SpacesChanged`. Switch with the Mac's shortcuts (`MacAction.Desktop1`…`Desktop9`,
   `DesktopLeft`, `DesktopRight`); `switchSpace`, `addSpace` and `removeSpace` throw
   `HelperException.Unsupported` in version 1.
9. `HelperEvent.Disconnected` ends the stream; the session goes on without the helper.
10. Settings: list `store.helpers()` and offer "Forget" with `store.remove(id)`. The Mac keeps the
    phone until it is removed in the helper's settings window.
