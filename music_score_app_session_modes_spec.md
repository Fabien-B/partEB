# Master / Musician Session Mode Specification

## Session model

A session groups multiple devices on the same LAN.

A session contains:

- a session name
- a session password, used only for master privilege elevation
- a current session song
- a list of connected users/devices
- each user’s display name
- each user’s selected instrument
- each user’s current local song

## Roles

There are two roles:

### Musician

A musician:

- can join any visible LAN session without a password
- can browse and switch songs locally at any time
- can see the session current song
- sees a “Return to session song” action when their current local song differs from the session current song
- can become master by entering the session password

### Master

A master:

- has all musician permissions
- can set the session current song
- can command all connected devices to switch to a selected song
- affects all connected devices, including other masters
- is not locked to the session current song and may switch locally to another song at any time

## Synchronization behavior

The session maintains one authoritative current session song.

When a master changes the session song:

1. The session current song is updated.
2. All connected devices are notified.
3. All devices automatically switch to the new song.
4. Users may later switch locally to another song without affecting the session current song.
5. Users whose local song differs from the session current song are considered out of sync.
6. Out-of-sync users see an action allowing them to instantly return to the current session song.

Suggested labels:

- “Return to session song”
- “Go to current song”
- “Sync with session”

## Master resilience

The session must not depend on the continued presence of any master.

If all masters disconnect unexpectedly:

- the session remains active as long as at least one device remains connected
- the current session song remains available
- musicians remain connected
- any musician can become master by entering the session password
- no specific host device is required to recover control of the session

## Long-running LAN behavior

The expected use case is a full rehearsal day on a dedicated WiFi network, including long idle periods where devices sleep or the app is not used.

The session should behave as a LAN room:

- users should not need to manually rejoin after waking the device
- temporary socket loss should not be treated as leaving the session
- walking out of WiFi range should not be treated as leaving the session
- temporary router shutdown should not create a new unrelated session
- a device should recover automatically when the app returns to foreground or the device wakes
- a session should remain available as long as at least one device on the LAN still has the latest session state
- stale connection indicators should be avoided; the UI should distinguish reconnecting from connected
- setting the session song should require a live coordinator connection or a recovered coordinator role
- if the LAN was split and later reunites, devices should converge back to one session automatically

To avoid battery drain:

- the app should not try to keep every device awake all day
- background devices may stop heartbeats or use a much slower heartbeat
- recovery should happen through LAN discovery and state reconciliation when the device wakes
- foreground service use should be limited to cases where this is necessary and visible to the user

When the device is away from the router or the router is unavailable, the session page should keep the remembered session visible in a reconnecting/offline state. It should not show a fresh empty session or require the user to create/join again.

## Session creation

When the device is not currently in a session, the side panel shows:

- “Create session”

Selecting this item opens a page containing:

- session name field
- session password field
- create action

After creation:

- the creator automatically joins the session
- the creator automatically becomes master
- the session becomes discoverable on the LAN

## Session management

When the device is already in a session, replace “Create session” with:

- “Manage session”
- or “Session”

The session management page is accessible to both musicians and masters.

The page displays:

- session name
- current user role
- current session song
- connected users/devices
- each user’s display name
- each user’s selected instrument
- each user’s current local song or synchronization status
- action to leave the session
- action to become master when currently musician

Additional master-only actions may include:

- changing the session password
- renaming the session
- ending the session

## User settings

Add a user display name field to the application settings.

This display name is used:

- in the session participant list
- for LAN discovery and identification
- in session activity messages such as “Alex changed the session song”
