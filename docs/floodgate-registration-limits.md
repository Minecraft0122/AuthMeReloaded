# Floodgate: separate Java and Bedrock registration limits

AuthMe can apply its per-IP registration quota separately to Java and Bedrock
accounts. With the default settings, one IP can register **one Java account and
one Bedrock account**. A second account of the same edition is rejected.

    settings:
      restrictions:
        maxRegPerIp: 1
        separateFloodgateRegistrationLimits: true

These settings are added to the generated configuration. Existing administrator
values for maxRegPerIp are preserved: set it to 1 for the one-plus-one policy.
Other positive limits apply to each edition independently; 0 keeps the existing
unlimited behavior. Disabling separateFloodgateRegistrationLimits restores a
combined quota.

## Installation and identity

- Install Floodgate 2.x on the **same backend server** as AuthMe. Floodgate is an
  optional dependency; AuthMe still works without it and uses the combined quota.
- When using Geyser/Floodgate on a proxy, also configure Floodgate on the backend
  with the matching key and enable Floodgate data forwarding on the proxy.
  A proxy-only installation cannot supply the backend API used here.
- Identity comes from FloodgateApi.isFloodgatePlayer(player.getUniqueId()),
  including linked Bedrock accounts. Username prefixes and ViaVersion protocol
  numbers are not used to decide which quota applies.
- Linking a Java and Bedrock identity to the same AuthMe username still refers
  to a single AuthMe account. This feature does not create duplicate usernames.

## Persistence and existing accounts

The database gains a client_type column (configurable through
DataSource.mySQLColumnClientType). AuthMe automatically adds it on startup for
SQLite, MySQL/MariaDB and PostgreSQL. New accounts store JAVA or BEDROCK as part
of the account insert, so offline players and restarts do not reset the quota.
The recorded edition stays unchanged when a linked account subsequently logs in
using another client.

Existing accounts initially have type UNKNOWN. Where an old account has a
stored UUID, Floodgate's isFloodgateId API can recognize an unlinked Bedrock
account. Other unknown accounts conservatively occupy both quotas until a
successful login with Floodgate available records their edition. This is needed
because old AuthMe databases may not store UUIDs, and linked Bedrock accounts use
Java UUIDs. AuthMe does not guess based on names or call an online-player API for
offline identities. Have existing players log in once before relying on the
separate quotas for their IP.

Quota lookup considers both registration IP and last-login IP, deduplicated.
An account occupies its slot immediately after registration, including when
forceLoginAfterRegister is enabled, and changing IP does not erase the original
registration quota. Unregistering the account releases its slots.

## Existing exceptions and scope

The existing authme.allowmultipleaccounts permission, loopback-address exception
and trusted API/admin registration paths remain unchanged. Email-specific limits
also remain separate from this feature. IPs must be correctly forwarded by your
proxy for per-IP limits to be meaningful.

Concurrent registration checks and inserts for the same IP are serialized within
one AuthMe server instance. Multiple AuthMe servers sharing a database do not
share this in-process lock.

## Validation

Regression tests cover both registration orders, offline accounts, repeated
same-edition registrations, configurable limits, disabled/missing Floodgate,
legacy identities, persistence failures and simultaneous registrations. SQL
integration tests cover persisted identity, registration/last-IP deduplication,
unregistering and SQLite schema upgrades. Live Java/Bedrock client testing is
still needed for the deployment's Geyser/Floodgate forwarding configuration.

API reference:
https://github.com/GeyserMC/Floodgate/blob/master/api/src/main/java/org/geysermc/floodgate/api/FloodgateApi.java
