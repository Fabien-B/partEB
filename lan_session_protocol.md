# PartEB LAN Session Protocol

## Goals

- Discover sessions on the same LAN without a server.
- Let musicians join visible sessions without a password.
- Require the password only for master elevation.
- Keep a session alive while at least one device remembers it.
- Allow any awake subset of devices to continue operating without a coordinator.
- Recover automatically after device sleep, app backgrounding, WiFi roaming, or temporary socket loss.
- Heal temporary LAN partitions without creating permanent split sessions.
- Avoid battery drain during long idle periods.
- Keep protocol messages simple JSON over TCP.

## Transport

Discovery uses Android NSD / DNS-SD.

- Service type: `_parteb-session._tcp.`
- Service name: `PartEB - <session name> - <device id prefix>`
- Port: TCP server port opened by the advertising peer.

The advertised TXT record contains:

- `protocol=1`
- `sessionId=<uuid>`
- `sessionName=<human readable name>`
- `deviceId=<device id>`
- `coordinatorId=<device id>` for compatibility with older builds
- `epoch=<integer>`
- `revision=<integer>`

Session traffic uses direct TCP peer connections between devices in the same session. Messages are newline-delimited UTF-8 JSON objects.

## Stable IDs

Each device generates and persists:

- `deviceId`: UUID stored in profile settings.
- `displayName`: existing user display name.

Each session has:

- `sessionId`: UUID generated when created.
- `epoch`: compatibility field; mesh peers do not elect a coordinator.
- `revision`: monotonically increasing local state version.

## Roles

`role` is one of:

- `musician`
- `master`

Master privilege is session state, not connection ownership. Multiple devices may be masters.

## Peer Mesh

Every joined device:

- advertises its own peer endpoint
- accepts TCP peer connections
- connects to discovered peers for the same `sessionId`
- exchanges full session state and commands directly
- keeps operating if any other peer sleeps or disappears

There is no authoritative network owner. State is replicated across visible peers.

## Partition Healing

Every device maintains the latest full session state.

The WiFi router may be switched off, devices may wander out of range, or Android may temporarily disconnect WiFi while sleeping. These cases create a LAN partition. A partition must be treated as a temporary connectivity problem, not as a reason to create a new unrelated session.

Each device persists the latest known session identity and state:

- `sessionId`
- `sessionName`
- `epoch`
- `revision`
- password hash and salt
- current session song
- played song ids
- local participant identity and role
- last explicit `session.end` marker, if any

Rules:

- Devices that already know a non-ended session must revive the same `sessionId`; they must not generate a new `sessionId` just because discovery is temporarily empty.
- A device may advertise itself as a peer for the remembered `sessionId` even if no other peer is visible.
- Peers advertise the remembered `sessionId`, `epoch`, `revision`, `deviceId`, and compatibility `coordinatorId`.
- When partitions merge, peers connect directly and merge replicated session state.
- State changes made while partitioned are accepted only if they have a monotonically increasing `revision` and an operation id unique per device.
- For concurrent master commands, deterministic conflict resolution is used: highest `revision` wins; if equal, compare command timestamp; if still equal, compare source `deviceId`.
- Participant presence is merged by `deviceId`, keeping the newest participant record.
- Explicit `session.end` wins over revival only if it has a valid higher revision or an end marker newer than the local remembered state.
- The UI should show `reconnecting` or `offline session` during a partition, not `not connected`, unless the user explicitly leaves or the remembered session expires.

The goal is eventual convergence: after the WiFi/router returns, all devices with the same remembered session settle on one session state.

## LAN Room Lifecycle

For the dedicated rehearsal WiFi use case, membership is defined by LAN presence rather than a manual join action.

- A device connected to the rehearsal WiFi should automatically discover and join the active PartEB session.
- If no active session is found after a short discovery window, the device may create or revive the LAN room.
- The app should remember the latest known session state locally.
- A sleeping or backgrounded device may drop TCP sockets and NSD registration.
- Dropping a socket is not the same as leaving the session.
- On wake or app foreground, the device should restart discovery, reconnect to visible peers, and publish its latest local participant state.
- If other devices disappeared while sleeping, the awake subset keeps operating and merges when peers return.
- A session ends only when a master explicitly ends it, or when no device has seen the session on the LAN for a long expiry window.

The LAN room therefore behaves as durable rehearsal state, while individual TCP connections are disposable.

## Battery Policy

The protocol should avoid keeping devices awake solely to preserve a socket.

- Use active heartbeats only while the app is foregrounded, displaying session content, transferring files, or accepting peer connections.
- Use a slower idle heartbeat when the app is backgrounded but the device remains awake.
- Allow Android to suspend sockets during sleep.
- On wake, recover through discovery and state reconciliation instead of relying on an always-on connection.
- Avoid high-frequency multicast or broadcast traffic.
- Avoid holding WiFi or multicast locks except during short discovery windows, peer advertisement, or active transfers.

## Session State

The authoritative state is:

```json
{
  "sessionId": "uuid",
  "epoch": 1,
  "revision": 12,
  "sessionName": "Rehearsal",
  "passwordHash": "base64",
  "passwordSalt": "base64",
  "currentSongId": "song-id",
  "playedSongIds": ["song-id"],
  "participants": [
    {
      "deviceId": "uuid",
      "displayName": "Alex",
      "instrumentId": "clarinet",
      "localSongId": "song-id",
      "role": "master",
      "lastSeenMs": 1710000000000
    }
  ]
}
```

Passwords are never sent or advertised in clear text. For the first implementation, use PBKDF2-HMAC-SHA256 with a per-session salt. Store and compare only the hash.

## Message Envelope

Every message is a single JSON object:

```json
{
  "type": "message.type",
  "protocol": 1,
  "sessionId": "uuid",
  "deviceId": "uuid",
  "requestId": "uuid",
  "payload": {}
}
```

`requestId` is optional for broadcasts, required for request/response pairs.

## Join Flow

Peer connects to a discovered peer TCP port and sends:

```json
{
  "type": "join",
  "protocol": 1,
  "sessionId": "uuid",
  "deviceId": "uuid",
  "requestId": "uuid",
  "payload": {
    "displayName": "Alex",
    "instrumentId": "clarinet",
    "localSongId": "song-id-or-null"
  }
}
```

Remote peer replies:

```json
{
  "type": "state.full",
  "protocol": 1,
  "sessionId": "uuid",
  "deviceId": "remote-device-id",
  "requestId": "same-request-id",
  "payload": {
    "state": {}
  }
}
```

Peers exchange `state.full` after connecting; the merged state is then broadcast to connected peers.

## Local Presence Updates

Clients send this whenever display name, selected instrument, or local song changes:

```json
{
  "type": "participant.update",
  "payload": {
    "displayName": "Alex",
    "instrumentId": "clarinet",
    "localSongId": "song-id-or-null"
  }
}
```

Coordinator updates the participant and broadcasts `state.patch`.

## Become Master

Client sends:

```json
{
  "type": "master.elevate",
  "requestId": "uuid",
  "payload": {
    "password": "plain-text-user-input"
  }
}
```

This is sent only inside a TCP connection, never via discovery. Current builds validate the password locally from replicated session salt/hash and then publish the local participant role.

Success:

```json
{
  "type": "master.elevate.ok",
  "requestId": "uuid",
  "payload": {
    "role": "master"
  }
}
```

Failure:

```json
{
  "type": "error",
  "requestId": "uuid",
  "payload": {
    "code": "bad_password",
    "message": "Wrong password"
  }
}
```

## Master Commands

Only masters should send these. Current builds enforce this locally before sending.

### Set Session Song

```json
{
  "type": "session.set_song",
  "payload": {
    "songId": "song-id"
  }
}
```

Coordinator behavior:

1. Set `currentSongId`.
2. Add `songId` to `playedSongIds`.
3. Set every participant `localSongId` to `songId`.
4. Broadcast `command.open_song`.
5. Broadcast `state.patch`.

Command broadcast:

```json
{
  "type": "command.open_song",
  "payload": {
    "songId": "song-id",
    "sourceDeviceId": "master-device-id"
  }
}
```

Each device opens the default available part for its selected instrument, falling back to the song detail screen.

### Rename Session

```json
{
  "type": "session.rename",
  "payload": {
    "sessionName": "New name"
  }
}
```

Coordinator updates state and NSD TXT/service name where supported.

### Change Password

```json
{
  "type": "session.change_password",
  "payload": {
    "newPassword": "plain-text-user-input"
  }
}
```

Coordinator generates a new salt, stores a new hash, and broadcasts a state patch without the plain password.

### End Session

```json
{
  "type": "session.end"
}
```

Coordinator broadcasts:

```json
{
  "type": "session.ended",
  "payload": {
    "reason": "ended_by_master"
  }
}
```

All devices leave the session and close connections.

## State Patch

For simplicity, initial implementation may broadcast full state after each mutation:

```json
{
  "type": "state.full",
  "payload": {
    "state": {}
  }
}
```

Later versions may add JSON Patch under `state.patch`.

## Heartbeat

Every device sends:

```json
{
  "type": "ping",
  "payload": {
    "timeMs": 1710000000000
  }
}
```

Coordinator replies:

```json
{
  "type": "pong",
  "payload": {
    "timeMs": 1710000000000
  }
}
```

Interval: 5 seconds.

Timeout: 15 seconds.

Sleeping participants are retained as soft presence; TCP disconnection is not treated as leaving the session.

## Versioning

All messages include `protocol`.

If a device receives an unsupported protocol version, it replies:

```json
{
  "type": "error",
  "payload": {
    "code": "unsupported_protocol",
    "message": "Unsupported protocol version"
  }
}
```

## First Implementation Scope

Implement in this order:

1. Persist `deviceId`.
2. Define serializable protocol data classes.
3. Implement local TCP peer server for created or remembered sessions.
4. Implement peer join over discovered host/port.
5. Add NSD advertise/discovery.
6. Add state broadcasts and master commands.
7. Add heartbeat and soft participant presence.
8. Add partition healing through peer state merge.
