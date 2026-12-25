# Together Forever Fixed

A performance rewrite of the **Together Forever** challenge mod for
**Minecraft 26.1 (Fabric)**. Link up with your friends using a **lead**,
stay chained together, and share everything — inventory, hotbar, health,
hunger, XP, potion effects and lives. Works with 2 or more players.

> This is a fan-made fixed rewrite of the original Together Forever mod
> by joel (CC0-1.0). Not affiliated with Mojang or Fabric.

## How to play

| Action | How |
| --- | --- |
| Link to a friend | Hold a **lead** and right-click them (uses 1 lead) |
| Unlink | Right-click a linked friend with **shears** (cuts the lead, you get the lead back) — or with a **lava bucket**, like the original mod (works on links carried over from the old version) |
| Stay together | You can't move more than **7 blocks** away from anyone you're linked to — a vanilla-style lead line is drawn between you |
| Corner routing | The lead line bends around blocks that sit between you instead of clipping through them |
| Brace / crouch resist | **Crouch** to anchor yourself — a crouching player is never pulled, and crouching blocks emergency corrections on both ends of a link |
| Piggyback carry | Empty-hand right-click a linked friend who is **crouching** to climb on their back; **Shift** or **Jump** hops off |
| Partner indicator | A gold marker floats over linked partners on screen; an off-screen arrow with name and distance points to partners behind you or out of view |
| Shared inventory cursors | When linked players open inventory/container screens, each client shows the others' mouse cursor, name tag, and carried item (throttled to 50 ms and only while a container is open) |

Linked players form a chain, so you can link a whole group friend-to-friend
(A–B, B–C, …) and everyone stays together. Going through a portal or
logging back in pulls the group back together, dying together means
everyone dies together, and you respawn together. XP earned by anyone is
shared by the whole group, and potion effects spread to every linked
player (strongest amplifier and longest duration win).

The lead also behaves like a swing rope: airborne players keep their
tangential swing motion instead of just getting yanked straight back.
Eating chorus fruit, throwing an ender pearl, using a firework rocket
while elytra-flying, and crossing portals pull the whole linked group
along. First links award **What Could Go Wrong?** (2 players),
**Blame the Third Person** (3 players), and **One Braincell** (4+ players).

## Admin commands

All `/together` commands require gamemaster permission (permission level 2 / op).

| Command | What it does |
| --- | --- |
| `/together list` | List every active chain and its length |
| `/together link <first> <second> [length]` | Force-link two players (default 7 blocks, 1–64 with a length) |
| `/together link <first> <second>` (already linked) | Updates the existing chain's length |
| `/together unlink <player> <other>` | Force-unlink two specific players |
| `/together unlink <player> all` | Cut every chain attached to a player |
| `/together length <first> <second> <length>` | Change an existing chain's max length (1–64 blocks) |
| `/together unlinklock` | Toggle player unlinking (default: unlocked) |
| `/together unlinklock on` | Lock unlinking — normal players can't cut leads with shears/lava buckets; admins still can |
| `/together unlinklock off` | Unlock unlinking — players can cut leads normally again |
| `/together unlinklock status` | Show whether player unlinking is locked |

Changes persist across restarts and sync to every connected client instantly.

## Installing

- **Server:** put the jar in the server's `mods/` folder. This is where
  all the linking, shared inventory/stats and tether checks run, so the
  server stays in charge even for players without the mod.
- **Players:** put the same jar in each player's `mods/` folder too.
  Clients with the mod get the smooth lead rendering and pull. Without
  it, the server still enforces the chain, you just won't see the lead line.

Requirements: Minecraft **26.1**, Fabric Loader, Fabric API, Java 25.

## Downloading the jar

The jar is built by GitHub Actions (Gradle is never run locally):

1. Open the **Actions** tab → latest successful `build` run → download the
   `together-forever-fixed` artifact, **or**
2. Grab it from **Releases** (a release is published for every `v*` tag).

## Building locally (optional)

```bash
./gradlew build
```

Requires JDK 25. The mod jar lands in `build/libs/`.

## What was fixed / why it's fast now

The original mod recomputed an expensive block-routing path solve every
tick, scanned for hostiles/crops along the chain every tick, copied the
whole shared inventory every tick, and synced stats every tick. This
rewrite keeps the same gameplay with a lean design:

- **No server path solver** — distance checks are primitive math on the
  server. Corner routing is a client-only render trick: one raycast only
  when a link is stretched, then the lead bends around box corners.
- **Server-authoritative tether** — one distance check per link per tick
  with primitive math; the client applies a small pull when stretched
  (skipped while crouching), and the server only teleports someone who is
  more than 10 blocks past the limit.
- **Shared inventory without copying** — linked players literally share
  the same inventory/equipment backing lists, so vanilla's own per-tick
  menu sync sends only the changed slots to everyone (no full-inventory
  broadcasts). A cheap signature check every 10 ticks (reused arrays, no
  `ItemStack` copies) saves a persistent snapshot.
- **Shared health/hunger/XP/effects** — synced every 2 ticks using
  per-group deltas, so one friend's damage, healing, eating, XP or potion
  applies to everyone. No allocation on the effect path.
- **Cached groups** — connected groups are rebuilt only when a link is
  added/removed, never per tick.
- **Payloads only on change** — link sync packets are sent when a link is
  created/cut, its length changes, or a player joins/respawns — never per
  tick.

## Credits

- Original mod: **joel** (Together Forever 3.0.0 for 26.1, CC0-1.0)
- This fixed rewrite: **ziyyhhk**
