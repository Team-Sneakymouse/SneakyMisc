# Elevators

Every elevator floor has its own available cab. Calls open that elevator floor's doors immediately, including when other elevator floors are open or occupied transit cabs have exhausted capacity.

Elevator travel uses a separate, physically isolated transit cab. All cabs have a fixed **5 × 5 block interior, 5 blocks high**, with a three-block-wide, four-block-high animated doorway. Style tags identify wall designs only. Build the matching interiors yourself; registering a transit cab adds permanently closed doors with the same appearance and collision as elevator-floor doors. Registration does not copy the interior blocks. Existing registered transit cabs receive doors when the plugin loads.

## Setup

1. Create a named elevator with a style: `/elevator create tower stone`.
2. Stand at the center of an elevator floor's cab, at feet level, facing its doorway. Run `/elevatorfloor create tower-G`. Repeat for other elevator floors.
3. Build one or more matching transit cabs away from play areas. Stand at each cab's center facing its doorway, then run `/elevatorcab create stone1 stone` (use a unique name for each).
4. Look at an item frame within five blocks and run `/elevatorfloor link tower-G`. A frame inside `tower-G` becomes a keypad; a frame anywhere outside that cab becomes a call control for `tower-G`. Call frames also work with an adjacent vanilla button. Sneak-clicking that button opens the keypad when inside the cab.

Anchors snap to the block center and the nearest cardinal facing. The door is three blocks in front of the anchor. Interior membership uses account feet positions within the five-by-five footprint and five-block height, excluding the doorway/corridor.

Alternatively, right-click an unlinked frame while holding an item named `tower-G` for either kind of control. The frame's position determines its role when linked, independently of where you stand. Linking needs `sneakymisc.elevatorfloor` permission. The confirmation tells you whether a keypad or call control was linked. If you move a frame or change its role, run the link command again.

Place transit cabs beyond the configured proximity voice range of **both ordinary play areas and every other transit cab**. Putting them underground alone does not guarantee voice isolation. Verify spacing on the live server with the actual voice configuration.

## Using an elevator

- Call controls open or reopen doors. Reopening while a departure closes cancels that departure.
- Select tens first, then ones: `0`, `5` selects elevator floor 5, and `0`, `1` selects G (floor 1 is the ground floor). The second digit evaluates automatically. The bottom row is 0, G, B. G and B select immediately. Reopen the keypad to reset partial input.
- The first valid destination selection starts departure for everyone inside when doors finish closing.
- During elevator travel, purple trail particles move between explicit endpoints along the transit cab walls opposite the direction between departure and destination heights. Trails accelerate quadratically throughout travel, without slowing before the abrupt arrival. The opening drift is four times slower, with full-height flight time dropping from 128 to 3 ticks. Emission runs every tick and increases from about 2 to 48 particles per tick, with randomized heights, wall offsets, and counts to avoid synchronized sheets. Same-height travel uses stationary sparkles. On arrival, 144 purple trails move a short distance through the destination cab at the final transit speed, then leave a brief stationary shimmer at their endpoints.
- Every `minecraft:light` block inside the transit cab interior is set to level 15 when elevator travel reserves the cab, including travel started from the transit keypad. When the reservation ends for any reason, they are set to level 1. Light blocks are found again each time rather than remembered; if the server stops mid-travel, they stay at 15 until the cab's next elevator travel ends.
- Elevator music starts immediately. With SneakyBackingTracks installed it plays through voice chat as plot music: `elevator.ogg` in `plugins/SneakySendSound/audio/`, on the players' Plots slider, muted by `/music off`. It fills the transit cab and replaces the district music there instead of playing over it. Everyone inside hears it, including accounts summoned in, and it stops on arrival, for anyone who leaves the cab, and when the elevator travel ends for any other reason. Without SneakyBackingTracks, or when that music cannot play (no SneakySendSound or voice chat server, `elevator.ogg` missing, a SneakyBackingTracks without `PlotMusic`), the resource pack sound `lom:elevator` plays instead: it follows each boarding account and finishes naturally even after arrival or teleporting away, and accounts summoned in hear no music.
- Elevator travel keeps the existing timing. Occupants who teleport away stay away; accounts summoned into the transit cab arrive with its current occupants.
- Restricted floors (`/elevatorfloor restrict <name-floor> true`) can only be selected by players with `sneakymisc.elevator.floor.<name-floor>`. Only the selector needs the permission: the cab takes everyone inside to the destination, even if the selector leaves before the doors finish closing. Restrictions persist in `elevators.yml` under `restricted-floors`.
- Arrivals into an occupied/open elevator floor happen immediately. They cancel any departure still closing there and interrupt keypad users inside with half a heart of damage and an amethyst sparkle sound. Damage is allowed to be lethal.
- Compatible transit cabs are shared by every elevator with the same style. If all are reserved or physically occupied, selection shows an at-capacity message; calls still work. A missing style pool shows a setup error instead.
- An empty transit cab remains reserved until its original arrival time. With nobody arriving, it does not interrupt the destination.

## Build rules

SneakyPlots checks every elevator control as `sneakymisc:elevator`, not as the button or item frame it is made of. Its rules need one grant for everyone to use elevators everywhere, which the `rules.yml` it ships with has:

```yaml
palettes:
  elevators-use:
    interact: [sneakymisc:elevator]
    interact_entity: [sneakymisc:elevator]
grants:
  - allow: elevators-use
    where: everywhere
```

- `interact` covers a button beside a linked call frame. `interact_entity` covers linked frames: call controls, keypads and transit keypads.
- Without that grant, elevators only work where a grant covers `*`. Rules for buttons and item frames don't apply to them. Add the grant before installing a SneakyMisc that has this.
- Other buttons and frames keep their own ids, as does a button beside a call frame whose elevator floor no longer exists.
- Restricted floors are checked by this plugin, not by SneakyPlots.
- Linked frames are marked when they are linked. Frames linked earlier are marked when their chunk loads, and once for already-loaded chunks at server start.
- With a SneakyPlots that can't name blocks, a warning is logged at startup and call buttons are checked as ordinary buttons. Without SneakyPlots nothing changes.

## Management

| Command | Purpose |
| --- | --- |
| `/elevator list` | List elevators, styles, and elevator floors |
| `/elevator reload` | Re-read `elevators.yml`. The file is read in the background and the result is reported when it is applied. Refused while any elevator travel is active or another reload is running; cancelled if travel starts during the read. Closes open keypads and rebuilds doors |
| `/elevator style <name> <style>` | Change an inactive elevator's style |
| `/elevator delete <name>` | Delete an inactive elevator and its animated doors |
| `/elevator call <name-floor>` | Open an elevator floor, cancelling an uncommitted departure |
| `/elevatorfloor open <name-floor>` | Same as call |
| `/elevatorfloor close <name-floor>` | Cancel an uncommitted departure and close doors |
| `/elevatorfloor restrict <name-floor> <true\|false>` | Require (or stop requiring) `sneakymisc.elevator.floor.<name-floor>` to select the floor |
| `/elevatorfloor delete <name-floor>` | Remove an inactive elevator floor and its animated doors |
| `/elevatorcab link <name>` | Link an inside item frame as a transit keypad |
| `/elevatorcab list` | List transit cabs, styles, and locations |
| `/elevatorcab style <name> <style>` | Change an inactive transit cab's style |
| `/elevatorcab delete <name>` | Remove an inactive transit cab and its generated doors; leave the built interior |

Elevator and transit-cab names accept letters, digits, and underscores. Styles accept lowercase letters, digits, underscores, and hyphens. Elevator floor labels are G (the ground floor, also floor 1), 2–99, or B (the only basement), without leading zeros. Floor 0 does not exist. Commands also accept the aliases `1` for G and `B1` for B and always store the canonical label, so `/elevatorfloor create tower-1` creates `tower-G`.

Elevator and transit-cab commands need `sneakymisc.elevator`; elevator-floor commands need `sneakymisc.elevatorfloor`. Ordinary control use needs no management permission.

Setup is stored in `plugins/SneakyMisc/elevators.yml`. The file accepts canonical labels (no aliases), plus `0` and `1` from before those rules: such a floor keeps its name, so linked frames and permissions still find it. On its keypad `0`, `1` selects the old floor 1 (not G). New floors can't be given these labels. A basement saved as `B1`, its name from 2026-10-30 to 2026-12-26, loads as B and keeps its doors, linked frames and restriction; `sneakymisc.elevator.floor.<name>-B1` still gives access to it. The next in-game change writes it to the file as `B`. `B2`–`B9` are invalid. Optional sections (`floors`, `restricted-floors`, `transit-cabs`) may be left out, but a value of the wrong type, such as `floors` written as a list or `restricted-floors: G` instead of a list, is an error and is never read as empty. Every `restricted-floors` entry must name a floor of that elevator. At startup an invalid entry is logged and left out, and everything else runs: a bad floor (for example `B0`) or transit cab goes alone, an elevator with a bad name, style or `restricted-floors` goes as a whole so a restricted floor never opens by mistake. Only a file that can't be read at all (invalid YAML, wrong `version`) disables all elevators; the rest of SneakyMisc still loads. A failed `/elevator reload`, including one where the file is missing, keeps the running elevators and their restrictions. Either way, changes are blocked until a reload succeeds so the file is not overwritten. Changes are also blocked while a reload is running. Fix the file and run `/elevator reload`. Legacy `elevator.yml` is ignored; recreate existing elevators. Active elevator travel and passenger information are not persisted. Interrupted or stranded occupants can use `/spawn`. Physically occupied transit cabs are skipped until empty.

## Transit keypads

Place an item frame inside a registered transit cab, look at it within five blocks, and run `/elevatorcab link stone1`. Alternatively, right-click the frame holding an item named `stone1` with `sneakymisc.elevator` permission. The frame displays the usual keypad model. Position it to match the keypads in the compatible elevator floors.

Clicking it does nothing during elevator travel. Clicking it from inside an idle transit cab, for example after being summoned or stranded there, starts elevator travel for everyone inside to a random elevator floor of the cab's style that the clicker may select. Restricted floors count only if the clicker has their permission. The trip has the usual music, timing, and arrival, and its trail particles move in a random direction. If no such floor exists, an error sound plays and nothing happens.

When a chunk loads, and once for already-loaded chunks at server start, keypad frames (elevator floor keypads and transit keypads) that show anything other than the `lom:elevator_gui` `panel` model are switched to it. This replaces legacy keypad items such as a jigsaw with integer custom model data. Call-control frames keep what they show.

Deleting a transit-cab registration removes its generated doors and clears the doorway; the rest of the built cab remains.

## Live verification

After rebuilding the physical elevators, verify the following with multiple accounts:

- Call at different elevator floors during active elevator travel, and exhaust the matching style's transit-cab pool.
- Click a transit keypad while summoned into an idle transit cab, with and without access to restricted floors.
- Reopen doors during departure; then arrive at another elevator floor while its doors are closing or someone is selecting a destination.
- Teleport out and summon another account in during elevator travel. Check preserved offsets/facing at rotated elevator floors and transit cabs.
- With SneakyBackingTracks and `elevator.ogg` in place, check that the district music gives way to the elevator music in the transit cab and returns on arrival, that `/music off` mutes it, and that the resource pack sound plays when the file is removed.
- Check upward/downward transit sparkles, the arrival shimmer, door movement, collision barriers, keypad models, music timing, and actual voice isolation. These require the server and resource pack and cannot be proven by JVM tests.
