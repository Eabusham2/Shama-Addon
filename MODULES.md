# Module reference

Every one of the **98 modules**, what it is for, and what each of its settings does.

Settings marked *(hidden until enabled)* only appear once the option above them is switched on, so the menu stays short until you need the detail. Anything named **(risky)** fabricates movement, rotation or timing you did not actually perform — those are off by default and can get you rubber-banded or kicked.

---

## Finding bases, stashes & players

The core of the addon. These look for other people's things — bases, stashes, farms, hidden players — using chunk data, packets, block patterns and timing.

### active-chunk-detector++

Marks chunks somebody else is keeping alive right now, and the regions they are busy in. Marks wear off when the activity stops.

**General**

- `chunk-range` — *default `16`*  
  How far out to show active chunks, in chunks.
- `active-for` — *default `45`*  
  How long a chunk stays marked after the last sign of life, in seconds. It drops off after that, so what you see is what is active now.
- `own-range` — *default `0`*  
  Ignore chunks this close to you, because you are what is keeping those alive. 0 uses the distance the server says it runs the world around you, which is the right answer on nearly every server.
- `chat-alerts` — *default `false`*  
  Say in chat when new active chunks turn up. One line at most every fifteen seconds, however many there are.

**Methods**

- `changes-unattended` — *default `true`*  
  Mark chunks beyond your own reach whose blocks keep changing with nobody in sight: a farm running, or somebody out of view. Hidden ground being swapped for real blocks does not count, and neither do water, lava and plants.
- `min-changes` — *default `5`, hidden until enabled*  
  How many changes it takes, within the active-for time.
- `mobs-moving` — *default `true`*  
  Mark chunks beyond your own reach where mobs or players are walking about. Out there everything stands frozen unless somebody else is close enough to keep it running.
- `held-in-memory` — *default `true`*  
  Mark chunks the server already had open when you came near them. Every step you take brings in a row of new chunks at once: the ones somebody is holding open come straight away, the rest have to be read from disk first. A quick group next to slow ones is marked. If the whole row arrives together there is nothing to compare, so nothing is.
- `adaptive-timing` — *default `true`, hidden until enabled*  
  Compare each chunk with the others in its own row instead of using a fixed time, so it works on quick and slow servers alike.
- `instant-within` — *default `75`, hidden until enabled*  
  With adaptive timing off: a chunk that arrives this many milliseconds after coming into range counts as already open.
- `held-group` — *default `4`, hidden until enabled*  
  How many quick chunks have to sit side by side. A player holds a whole patch of ground open, so one or two on their own mean nothing.

**Loaded regions**

- `loaded-regions` — *default `true`*  
  Box whole 512x512 regions that somebody else is keeping busy: chunk loaders, big bases and other places the server is working hard. Only chunks marked active above count, never the ones that are loaded because of you.
- `min-active-chunks` — *default `6`, hidden until enabled*  
  How many active chunks a region needs. They are remembered for five minutes, so flying over a region adds up.
- `region-box-y` — *default `64`, hidden until enabled*  
  Height to draw the region boxes at.
- `render-distance` — *default `2048`, hidden until enabled*  
  How far away regions are still drawn, in blocks.
- `line-color` — *default `rgba(0, 255, 0, 200)`, hidden until enabled*  
  Colour of the region boxes.

**Render**

- `box-y` — *default `63`*  
  Height to draw the boxes at. Sea level by default so they sit where you can see them.
- `color` — *default `rgba(90, 0, 160, 90)`*  
  Colour of the boxes.
- `shape-mode` — *default `ShapeMode.Both`*  
  Outline only, filled sides only, or both.
- `tracers` — *default `false`*  
  Draw a line from you to each active chunk.


### anomaly-scan++

Learns what ordinary ground looks like on this server, then flags the chunks that do not match — finds builds made from plain terrain that block lists never catch.

**General**

- `deviation` — *default `3.0`*  
  How far from normal a chunk has to sit before it counts, measured in standard deviations. 2 flags roughly one chunk in twenty and finds plenty of nothing; 3 is the usual sweet spot; 4 only fires on the obvious.
- `learn-first` — *default `120`*  
  How many chunks to measure before it starts judging anything. It cannot know what is unusual until it has seen enough ordinary ground, and too few makes it flag everything.
- `min-signals` — *default `2`*  
  How many separate properties must be off at once. One odd number happens naturally all the time; two or three together rarely does.
- `min-y` — *default `-60`*  
  Lowest height to measure.
- `max-y` — *default `60`*  
  Highest height to measure. Keeping this under the surface avoids trees and hills skewing the baseline.
- `scan-rate` — *default `3`*  
  How many newly loaded chunks to measure each tick. Lower this if the game stutters while flying.
- `chat` — *default `true`*  
  Report each anomaly in chat, along with which properties were off.
- `relearn-on-dimension` — *default `true`*  
  Throw the baseline away when you change dimension. The Nether looks nothing like the Overworld, so a baseline learned in one is meaningless in the other.

**Render**

- `range` — *default `16`*  
  How far out to keep showing flagged chunks, in chunks.
- `box-y` — *default `63`*  
  Height to draw the boxes at. Sea level by default.
- `weak-color` — *default `rgba(255, 220, 60, 70)`*  
  Colour for a chunk that only just crosses the line.
- `strong-color` — *default `rgba(255, 60, 60, 110)`*  
  Colour for a chunk far outside normal — the ones worth flying to.
- `shape-mode` — *default `ShapeMode.Both`*  
  Outline only, filled sides only, or both.


### anti-anti-esp++

Recovers blocks the server left out of your chunk data. It keeps what the server names in a place your client shows as plain rock, which is the server contradicting itself. Also finds block entities and storage, and can force the server to send the ground again.

**Modes** — All, Below_Zero, Below_20, Below_30

**Modes** — Command_Sequence, Relog_At_Y

**Modes** — Burst, Constant

**Modes** — Fixed, Oscillate, Jitter, Descend

**General**

- `range` — *default `160`*  
  How far out to keep what has been recovered, in blocks.
- `forget-on-update` — *default `true`*  
  Keep a recovered position until the server actually says that block changed, instead of dropping it after a timer. Hiding a block from chunk data is easy, but when somebody breaks it the server has to send a block update or your world would be wrong — so no update means it is still there. Works on anything, not just amethyst, and it sends nothing.
- `remember-for` — *default `600`, hidden until enabled*  
  How long a recovered position stays on screen, in seconds. Only used when forget-on-update is off — with that on, a position is kept until the server says it changed, which needs no timer.
- `chat` — *default `false`*  
  Report each recovery in chat.

**Channels**

- `block-changes` — *default `true`*  
  Read single block changes. Something being placed inside ground the server told you was solid is that ground exposed as a lie. Blocks being broken are ignored — that is activity, not a hidden find, and deep-activity++ is the module for it.
- `bulk-changes` — *default `true`*  
  Read bulk section updates as well. Mining and explosions arrive this way rather than one block at a time, so leaving this off misses most of what people are doing.
- `block-entities` — *default `true`*  
  Read block entities. Chests, hoppers, spawners and signs travel in their own packet with a real position attached, and the protection does not touch it — this is the most reliable channel there is.
- `particles` — *default `true`*  
  Read particles that name the block they come from, such as falling dust or dripstone drips. Only the blocks in the list below count; smoke, hits and mob effects say nothing about what is there.
- `sounds` — *default `true`*  
  Read sounds that name the block they come from: a chest opening, a furnace crackling, amethyst chiming. Only the blocks in the list below count, so footsteps, mobs and cave noise never mark anything.

**Filter**

- `beyond-send-range` — *default `true`*  
  Trust anything reported from further away than the server says it sends chunks. It announces that distance itself, so a position past it cannot have come from chunk data at all — it can only have arrived on one of the honest channels. That makes it certain rather than probable, and it needs no guessing about what your client is drawing.
- `only-hidden` — *default `true`*  
  Only keep positions where your client currently shows plain rock. That mismatch is the protection caught in the act: the server described something real in a place it told you was solid. Containers and grown crystals also count when they turn up in what looked like open air with nobody near enough to have placed them.
- `below-y-only` — *default `true`*  
  Only keep what is under the height below, which is where the ground gets replaced.
- `below-y` — *default `0`, hidden until enabled*  
  The height that limit uses.
- `blocks` — *default `chest, trapped_chest, barrel, ender_chest, shulker_box, hopper, furnace, blast_furnace, smoker, brewing_stand, spawner, beacon, conduit, enchanting_table, anvil, amethyst_cluster, budding_amethyst, amethyst_block, pointed_dripstone, ancient_debris, diamond_ore, deepslate_diamond_ore, obsidian, crying_obsidian`*  
  Which blocks are worth recovering. Anything not here is ignored even when the server slips up and mentions it. It is an item picker, matched against the block's item form.

**Force Data**

- `force-data` — *default `false`*  
  Try to make the server send the real thing rather than only listening for slips. It decides what to hide from two things it cannot verify: where you say you are, and where you say you are looking. Everything under this claims one of those is different from the truth, so all of it carries some risk — the options only appear once this is on.
- `look-down (risky)` — *default `false`, hidden until enabled*  
  Report your view as pointing straight down while your actual view stays put. If the rule is that you only get amethyst and dripstone you are looking at, then as far as the server is concerned you are always looking at the ground. Your aim on screen does not move, but rotation you never made is the classic thing anti-cheats watch for.
- `look-sweep (risky)` — *default `false`, hidden until enabled*  
  Turn the reported view right around between updates so every direction counts as looked at, not just downward. Covers far more ground than looking down alone, and looks correspondingly worse — a player does not spin like this.
- `claim-below-y (risky)` — *default `false`, hidden until enabled*  
  Report a height under the cutoff so the server stops swapping the ground for deepslate, then correct back the same tick. This is the one that gets you data from above ground, and it is also the most obvious — you are claiming to be somewhere you are not.
- `claim-y` — *default `-8`, hidden until enabled*  
  The height to report. It needs to sit under the cutoff to be worth anything.
- `force-rate` — *default `10`, hidden until enabled*  
  Ticks between attempts. Slower is quieter and less likely to be noticed.

**Render**

- `block-color` — *default `rgba(0, 255, 140, 220)`*  
  Colour for blocks recovered from change or block-entity packets.
- `hint-color` — *default `rgba(255, 190, 0, 180)`*  
  Colour for blocks given away by a particle or a sound.
- `shape-mode` — *default `ShapeMode.Both`*  
  Outline only, filled sides only, or both.
- `tracers` — *default `false`*  
  Draw a line from you to each recovery.

**Leak ESP**

- `leak-esp` — *default `false`*  
  Box every block entity the server lets slip, in chunk data and updates, and blocks it hides but still gives away through chest and crafter events, sounds and light. Captured all the time, shown while this is on.
- `leak-detection` — *default `LeakDetection.All`, hidden until enabled*  
  Which heights to show: everywhere, or only below 0, -20 or -30.
- `leak-block-filter` — *default `false`, hidden until enabled*  
  Only show the blocks in the list below.
- `leak-blocks` — *default `Blocks.CHEST, Blocks.TRAPPED_CHEST, Blocks.BARREL, Blocks.SHULKER_BOX, Blocks.ENDER_CHEST, Blocks.HOPPER, Blocks.SPAWNER, Blocks.CRAFTER`, hidden until enabled*  
  Blocks to show when the block filter is on.
- `leak-chat` — *default `false`, hidden until enabled*  
  Say in chat when a new leak shows up.
- `leak-show-nbt` — *default `true`, hidden until enabled*  
  Add the block entity's data to the chat line, with the full data on hover.
- `leak-hidden-hints` — *default `true`, hidden until enabled*  
  Also show blocks the server hides but gives away through events, sounds and light, not only real block entities.
- `leak-light` — *default `true`, hidden until enabled*  
  Find hidden lit blocks from the light the server still sends around them.
- `leak-range` — *default `256`, hidden until enabled*  
  Furthest leak to draw, in blocks.
- `leak-shape-mode` — *default `ShapeMode.Both`, hidden until enabled*  
  Draw the leak boxes as lines, sides or both.
- `leak-color` — *default `rgba(255, 170, 0, 80)`, hidden until enabled*  
  Colour of real block entities that leaked.
- `leak-hint-color` — *default `rgba(255, 60, 200, 80)`, hidden until enabled*  
  Colour of hidden blocks given away by events, sounds or light.
- `leak-tracers` — *default `true`, hidden until enabled*  
  Draw a tracer to each leak.
- `leak-custom-tracer-color` — *default `false`, hidden until enabled*  
  Use one tracer colour instead of each box's colour.
- `leak-tracer-color` — *default `rgba(255, 255, 255, 255)`, hidden until enabled*  
  Tracer colour when the custom tracer colour is on.

**Storage ESP bypass**

- `storage-esp-bypass` — *default `false`*  
  Boxes chests, ender chests, shulker boxes, spawners, furnaces, barrels, enchanting tables and hoppers. It finds them from the block states in chunk data as well as from block entities, so storage the server strips the block entity from still shows, and it remembers each one in this dimension until the block is broken.
- `storage-shape-mode` — *default `ShapeMode.Both`, hidden until enabled*  
  Draw the storage boxes as lines, sides or both.
- `storage-fill-alpha` — *default `0.25`, hidden until enabled*  
  How solid the box sides are, from 0 (clear) to 1 (solid).
- `storage-range` — *default `256`, hidden until enabled*  
  Furthest storage block to draw, in blocks.
- `storage-distance-fade` — *default `true`, hidden until enabled*  
  Fade boxes that are far away.
- `storage-tracers` — *default `false`, hidden until enabled*  
  Allow tracers; pick which kinds get one below.
- `storage-chests` — *default `true`, hidden until enabled*  
  Show chests and trapped chests.
- `storage-chest-color` — *default `rgba(156, 91, 0, 255)`, hidden until enabled*  
  Box colour for chests and trapped chests.
- `storage-chest-tracers` — *default `false`, hidden until enabled*  
  Draw a tracer to chests and trapped chests.
- `storage-chest-tracer-color` — *default `rgba(156, 91, 0, 255)`, hidden until enabled*  
  Tracer colour for chests and trapped chests.
- `storage-ender-chests` — *default `true`, hidden until enabled*  
  Show ender chests.
- `storage-ender-chest-color` — *default `rgba(117, 0, 255, 255)`, hidden until enabled*  
  Box colour for ender chests.
- `storage-ender-chest-tracers` — *default `false`, hidden until enabled*  
  Draw a tracer to ender chests.
- `storage-ender-chest-tracer-color` — *default `rgba(117, 0, 255, 255)`, hidden until enabled*  
  Tracer colour for ender chests.
- `storage-shulker-boxes` — *default `true`, hidden until enabled*  
  Show shulker boxes.
- `storage-shulker-color` — *default `rgba(134, 0, 158, 255)`, hidden until enabled*  
  Box colour for shulker boxes.
- `storage-shulker-tracers` — *default `false`, hidden until enabled*  
  Draw a tracer to shulker boxes.
- `storage-shulker-tracer-color` — *default `rgba(134, 0, 158, 255)`, hidden until enabled*  
  Tracer colour for shulker boxes.
- `storage-spawners` — *default `true`, hidden until enabled*  
  Show spawners.
- `storage-spawner-color` — *default `rgba(138, 126, 166, 255)`, hidden until enabled*  
  Box colour for spawners.
- `storage-spawner-tracers` — *default `false`, hidden until enabled*  
  Draw a tracer to spawners.
- `storage-spawner-tracer-color` — *default `rgba(138, 126, 166, 255)`, hidden until enabled*  
  Tracer colour for spawners.
- `storage-furnaces` — *default `false`, hidden until enabled*  
  Show furnaces, blast furnaces and smokers.
- `storage-furnace-color` — *default `rgba(100, 100, 100, 255)`, hidden until enabled*  
  Box colour for furnaces, blast furnaces and smokers.
- `storage-furnace-tracers` — *default `false`, hidden until enabled*  
  Draw a tracer to furnaces, blast furnaces and smokers.
- `storage-furnace-tracer-color` — *default `rgba(100, 100, 100, 255)`, hidden until enabled*  
  Tracer colour for furnaces, blast furnaces and smokers.
- `storage-barrels` — *default `true`, hidden until enabled*  
  Show barrels.
- `storage-barrel-color` — *default `rgba(100, 75, 50, 255)`, hidden until enabled*  
  Box colour for barrels.
- `storage-barrel-tracers` — *default `false`, hidden until enabled*  
  Draw a tracer to barrels.
- `storage-barrel-tracer-color` — *default `rgba(100, 75, 50, 255)`, hidden until enabled*  
  Tracer colour for barrels.
- `storage-enchanting-tables` — *default `true`, hidden until enabled*  
  Show enchanting tables.
- `storage-enchanting-color` — *default `rgba(200, 0, 0, 255)`, hidden until enabled*  
  Box colour for enchanting tables.
- `storage-enchanting-tracers` — *default `false`, hidden until enabled*  
  Draw a tracer to enchanting tables.
- `storage-enchanting-tracer-color` — *default `rgba(200, 0, 0, 255)`, hidden until enabled*  
  Tracer colour for enchanting tables.
- `storage-hoppers` — *default `false`, hidden until enabled*  
  Show hoppers.
- `storage-hopper-color` — *default `rgba(80, 80, 80, 255)`, hidden until enabled*  
  Box colour for hoppers.
- `storage-hopper-tracers` — *default `false`, hidden until enabled*  
  Draw a tracer to hoppers.
- `storage-hopper-tracer-color` — *default `rgba(80, 80, 80, 255)`, hidden until enabled*  
  Tracer colour for hoppers.

**Force Data: render refresh**

- `render-method` — *default `false`*  
  Make the server send the chunks around you again, so ground it sent but your client never drew shows up. The ways of doing it are below.
- `refresh-manual` — *default `false`*  
  Hold render distance at 'low-distance' the whole time. Untick it to go back.
- `y-drop` — *default `false`*  
  Snap render distance down to 'low-distance' when you go below 'trigger-y', and restore your original when you come back above it.
- `auto-refresh` — *default `true`*  
  Each time you cross below 'trigger-y', briefly drop then restore render distance to force nearby chunks to reload.
- `krypton-light-finder` — *default `false`*  
  Turn Krypton's light-finder on while active (only works if the Krypton mod is installed).
- `second-line` — *default `true`*  
  Refresh again at a deeper height. One pass near the surface and another further down catches things the first crossing was too high to reach.
- `second-y` — *default `-45`, hidden until enabled*  
  The deeper height. Same rule: it fires on the way down only.
- `catch-teleports` — *default `true`*  
  Also fire when you arrive below a line without having walked through it — an ender pearl, or the server moving you. Those skip the crossing entirely, so without this a pearl straight down never refreshes.
- `trigger-y` — *default `-4`*  
  The height that triggers a refresh. It fires the moment you cross it going down — you do not have to stay there, and it will fire again next time you come back down through it.
- `low-distance` — *default `2`*  
  The reduced render distance (in chunks) used by the methods above.
- `refresh-ticks` — *default `20`, hidden until enabled*  
  How many ticks auto-refresh stays collapsed before restoring.
- `expand-delay` — *default `0`, hidden until enabled*  
  Ticks y-drop waits before restoring after you go back above trigger-y.
- `fire-cooldown` — *default `3.0`*  
  How long a height has to wait before it can fire again, in seconds. Each height keeps its own time: bobbing up and down across one will not keep firing it, but falling fast through both still refreshes once for each.
- `verify-after` — *default `10.0`*  
  This long after a refresh, check the render distance is back where it was before that refresh and put it back if it is not. Only the first refresh in that time is checked — it is the one that saw your real setting; any that fire after it within the same stretch would only remember the lowered value.

**Force Data: refresh visualiser**

- `visualise` — *default `false`*  
  Shade the ground this module has forced through, anchored to the spot where it last ran rather than following you. Lets you see exactly what you've covered. Off by default.
- `area-chunks` — *default `8`, hidden until enabled*  
  How far the shading reaches from that spot, in chunks. Match it to your render distance to see the real coverage.
- `shade-y` — *default `63`, hidden until enabled*  
  Height to draw the shading at. Sea level by default so it sits where you can see it.
- `chunk-grid` — *default `false`, hidden until enabled*  
  Draw the individual chunk squares instead of one solid block of shading.
- `mark-centre` — *default `true`, hidden until enabled*  
  Mark the chunk the coverage is measured from.
- `area-color` — *default `new meteordevelopment.meteorclient.utils.render.color.SettingColor(0, 200, 255, 35)`, hidden until enabled*  
  Colour of the shaded area.
- `centre-color` — *default `new meteordevelopment.meteorclient.utils.render.color.SettingColor(255, 255, 0, 220)`, hidden until enabled*  
  Colour of the centre marker.

**Force Data: chunk reload**

- `chunk-reload` — *default `false`*  
  Make the server send the chunks around you again by leaving and coming back: with a run of commands (delhome, sethome, rtp, home), or by relogging when you go below a height. Unticks itself when the commands are done.
- `chunk-reload-key` — *default `Keybind.none()`*  
  Turns chunk-reload on and off without opening the menu.
- `reload-method` — *default `Method.Command_Sequence`*  
  Command sequence runs the commands below to force a chunk reload. Relog at Y is an auto relog: it stays on and relogs once each time you go below a height in the overworld, so the server sends you the chunks again. The command and timing settings only apply to Command sequence.
- `reload-auto-disable` — *default `true`*  
  Untick chunk-reload once the command sequence completes.
- `client-redraw` — *default `false`*  
  Also force the client to redraw all chunks locally when the sequence finishes (or immediately, if the command sequence is off).
- `command-sequence` — *default `true`*  
  Run the server command sequence below (delhome -> sethome -> rtp -> home) to force a real chunk reload.
- `reload-chat` — *default `true`*  
  Show progress messages in chat.
- `reload-loop` — *default `false`, hidden until enabled*  
  Keep running the command sequence while chunk-reload is ticked.

**Force Data: reload commands**

- `command-1` — *default `"delhome 1"`*  
  First command.
- `command-2` — *default `"sethome 1"`*  
  Second command.
- `command-3` — *default `"rtp"`*  
  Third command.
- `command-4` — *default `"home 1"`*  
  Fourth command.

**Force Data: reload timing**

- `reload-delay-ticks` — *default `15`*  
  Base delay between commands (20 ticks = 1s).
- `reload-random-jitter` — *default `5`*  
  Random extra ticks added to each delay.
- `reload-loop-cooldown` — *default `40`, hidden until enabled*  
  Extra delay before restarting when looping.

**Force Data: relog at Y**

- `relog-y-level` — *default `0`, hidden until enabled*  
  Relog when you go below this height. You have to have been at least 4 blocks above it for two seconds first, so it fires once per trip down.
- `relog-delay` — *default `3`, hidden until enabled*  
  Seconds to wait on the server list before joining back.

**Force Data: height spoof**

- `y-level-spoof (risky)` — *default `false`*  
  Tell the server you are at another height without moving you, so it sends what it hides from up here. Most anti-cheats catch this, and claiming a height far below you can count as a long fall and kill you.
- `y-level-spoof-key` — *default `Keybind.none()`*  
  Turns y-level-spoof on and off without opening the menu.
- `spoof-timing` — *default `Mode.Burst`*  
  Burst = flicker once then turn off. Constant = keep spoofing until you toggle it off.
- `spoof-pattern` — *default `Pattern.Fixed`*  
  How the fake Y is chosen: a fixed value, an oscillating wave, random jitter, or a smooth descent.
- `spoof-y-level` — *default `-10`, hidden until enabled*  
  Target Y level (Fixed/Oscillate/Jitter). Goes to the world floor and below.
- `spoof-spread` — *default `3`, hidden until enabled*  
  Oscillate: wave amplitude. Jitter: max random offset. Descend: blocks dropped per tick.
- `spoof-packets` — *default `1`, hidden until enabled*  
  Burst mode: how many spoofed packets to send before disabling.

**Block entity finder**

- `block-entity-finder` — *default `false`*  
  Find chests, hoppers, spawners and other containers below a set height from what the server sends with each chunk: a stash finder that also shows ones your game never draws.
- `y-threshold` — *default `40`*  
  Only keep block entities at or below this Y.
- `containers-only` — *default `true`*  
  Only storage (chests, barrels, shulkers, hoppers, furnaces...). Off = every block entity.
- `deduplicate` — *default `true`*  
  Keep one marker per position; don't re-add when a chunk reloads.
- `live-updates` — *default `true`*  
  Also read the raw BlockEntityUpdate packet stream, not just chunk packets.
- `catch-disguised-blocks` — *default `false`*  
  Flag block entities the server packs down to bedrock (Y<=spoof-y) to HIDE their real position. On servers that scrub stash coords, these low-Y ghosts are the tell that a stash exists nearby.
- `spoof-y` — *default `0`, hidden until enabled*  
  A block entity at or below this Y is treated as a hidden/spoofed position.
- `be-chat` — *default `true`*  
  Print each new find to chat.
- `alert-nbt` — *default `false`, hidden until enabled*  
  Include the block entity's NBT in the chat alert (observable data only).
- `max-stored` — *default `2000`*  
  Cap on finds kept/rendered.

**Block entity render**

- `be-render-distance` — *default `256`*  
  Only draw finds within this many blocks.
- `be-tracers` — *default `true`*  
  Line from camera to each find.
- `be-shape-mode` — *default `ShapeMode.Both`*  
  Box fill/outline.
- `be-fill-color` — *default `rgba(225, 0, 255, 40)`*  
  Colour of the filled faces of each box.
- `be-line-color` — *default `rgba(225, 0, 255, 255)`*  
  Box outline.
- `be-tracer-color` — *default `rgba(225, 0, 255, 160)`*  
  Tracer line.
- `mark-deep-chunks` — *default `false`*  
  Draw a flat box at sea level over any chunk that holds a block entity below deep-y, once it's past box range. Lets you spot deep-stash chunks from high ground / across the map.
- `deep-y` — *default `5`, hidden until enabled*  
  A block entity below this Y makes its chunk get a box.
- `be-box-y` — *default `63`, hidden until enabled*  
  Y level to draw the chunk box at (sea level by default).
- `be-box-distance` — *default `1024`, hidden until enabled*  
  Max horizontal distance to draw deep-chunk boxes.
- `be-box-color` — *default `rgba(255, 60, 60, 220)`, hidden until enabled*  
  Deep-chunk box color.

**Block entity hoppers**

- `hopper-signals` — *default `false`*  
  Read the comparator signal coming off nearby hoppers. A hopper that reports a changing signal is moving items, which gives away a sorting system or an active farm even when the storage behind it is walled in. Also available on its own as hopper-debug++; running both is harmless.
- `min-hoppers` — *default `4`, hidden until enabled*  
  How many hoppers must sit together before it's worth reporting.
- `hopper-color` — *default `rgba(255, 200, 60, 200)`, hidden until enabled*  
  Colour used for hopper clusters.

**Block entity hidden storage**

- `hidden-storage` — *default `false`*  
  Compare the containers the server tells you about against the ones your game is actually drawing. Anything the server sent but you can't see is buried, walled in, or behind a chunk that never rendered — which is exactly where stashes are.
- `min-hidden` — *default `4`, hidden until enabled*  
  How many unseen containers a chunk needs before it's reported.
- `pinpoint` — *default `true`, hidden until enabled*  
  Box each unseen container individually instead of just marking the chunk, so you know exactly where to dig.
- `hidden-color` — *default `rgba(255, 0, 200, 220)`, hidden until enabled*  
  Colour used for unseen containers.

**Block entity dense chunks**

- `stash-chunks` — *default `false`*  
  Also box whole chunks that are packed with block entities (a stash), not just the individual ones.
- `stash-threshold` — *default `30`, hidden until enabled*  
  How many block entities a chunk needs before it counts as a stash.
- `stash-marker-y` — *default `64`, hidden until enabled*  
  Y height to draw the dense-chunk marker at.
- `stash-color` — *default `rgba(255, 0, 120, 200)`, hidden until enabled*  
  Colour of the dense-chunk marker.

**Block entity depth guard**

- `depth-guard` — *default `false`*  
  Warn in chat as you approach the anti-cheat's Y limit, and remind you to re-log once you cross it. Chat only — it never disconnects you.
- `danger-y` — *default `-55`, hidden until enabled*  
  Y level that triggers the re-log reminder.
- `warn-distance` — *default `6`, hidden until enabled*  
  Blocks above danger-Y to start warning.


### base-detector++

Flags chunks emitting heavy particle activity (working bases).

**General**

- `score-by-type` — *default `true`*  
  Score particles by how base-like they are (witch 4, flame/enchant 3, smoke/portal/campfire 2, redstone/note 1) instead of counting each one as 1.
- `block-scoring` — *default `false`*  
  Also score chunks by player-placed blocks (workstations/storage/farming/lighting), on top of particle activity.
- `block-scan-interval` — *default `40`, hidden until enabled*  
  Ticks between block-scoring passes.
- `ignore-near-me` — *default `24`*  
  Leave out anything within this many blocks of you. Your own furnaces, campfires, portal, brewing and fights all throw particles the server sends you, and the chunk you are standing in is your doing, not a base you found. 0 counts everything.
- `threshold` — *default `25`*  
  Particle packets in the window to flag a chunk.
- `window-ticks` — *default `60`*  
  Length of the counting window, in ticks.
- `box-y` — *default `64`*  
  The Y height to draw the box/marker at.
- `line-color` — *default `rgba(255, 90, 255, 220)`*  
  Colour of the box outline.


### break-indicators++

Boxes blocks being broken, shrinking with progress.

**General**

- `color-at-start` — *default `rgba(255, 0, 0, 30)`*  
  Colour at the start (0% progress).
- `color-when-done` — *default `rgba(0, 255, 0, 60)`*  
  Colour at the end (100% progress).
- `line-color` — *default `rgba(255, 255, 255, 200)`*  
  Colour of the box outline.
- `shape-mode` — *default `ShapeMode.Both`*  
  How boxes are drawn: outline only, filled sides only, or both.
- `timeout-ticks` — *default `100`*  
  Forget a break if no update arrives for this many ticks (in case the finish/cancel packet is missed).


### chunk-finder++

Finds chunks somebody has been at: bases, stashes, overgrown farms and ground that was lived on. Every detection method is its own switch, with a chunk scanner and the sus finders alongside.

**Modes** — All, Fast, Thorough, Custom

**Modes** — All, Growables, Containers, Custom

**Modes** — Classic, Glow_Scan

**General**

- `ignore-near-me` — *default `2`*  
  Never flag chunks this close to you. Mining or building changes the very blocks this looks for, so without it your own work keeps flagging the chunk you are standing in.
- `chunk-delay` — *default `0.0`*  
  Hold each newly arrived chunk this long before scanning it. Flying somewhere new delivers chunks faster than they can be checked, and the queue starts dropping the oldest ones before they are ever looked at. A short delay lets the backlog clear first, so nothing is thrown away unscanned. 0 scans as fast as it can.
- `sensitivity` — *default `3`*  
  How many separate detections a place needs before it gets flagged, out of 20. 1 means a single hit is enough — noisy but misses nothing. 10 means it wants ten before it says anything. This is the only number most people need to touch.
- `scan-zone-size` — *default `1`*  
  Group chunks into zones this many across before deciding anything. 1 keeps every chunk separate, which is the most precise. Higher merges neighbours into one find, so a base spread over several chunks reports once instead of lighting up a whole grid. 6 is the widest, which covers a large base without swallowing unrelated ground.
- `custom-thresholds` — *default `false`*  
  Set each threshold by hand instead of letting the sensitivity slider work them out. Leave this off unless you want to fine-tune one particular detection.
- `methods` — *default `MethodPreset.All`*  
  Which detection methods to run. Fast = the cheap packet-based ones only (kind to your framerate). Thorough = everything including the block scans. All = same as Thorough. Custom = pick them yourself below.
- `scan-rate` — *default `4`*  
  How many newly loaded chunks to analyse each tick. Lower this if the game stutters while flying or after an RTP; raise it to find things sooner.
- `method-geology` — *default `true`, hidden until enabled*  
  Isolated mineral lines + deepslate anomalies (mined bases/tunnels).
- `method-entities` — *default `true`, hidden until enabled*  
  Kept pets / farm mobs above Y16 (villager, iron golem, fox, cat).
- `method-growth` — *default `true`, hidden until enabled*  
  Farm-scale kelp/vine columns.
- `method-velocity` — *default `false`, hidden until enabled*  
  Flag chunks that emit nonzero entity-velocity packets.
- `method-storage` — *default `true`, hidden until enabled*  
  Flag chunks packed with containers (stash / storage room).
- `storage-threshold` — *default `5`, hidden until enabled*  
  Containers in a chunk to flag it.
- `method-skylight` — *default `false`, hidden until enabled*  
  Roof detection (AnomalyColumnScanner method): flags surface columns that SHOULD see open sky but have blocked skylight above sea level = someone built a roof/overhang over them.
- `skylight-columns` — *default `20`, hidden until enabled*  
  Roofed columns in a chunk to flag it.
- `flat-clusters` — *default `false`*  
  Highlight patches of blocks laid out flat, the way a floor or a platform is. Terrain almost never produces a level slab of one material, so a flat patch is somebody having built one. The patch is drawn where it actually is rather than the whole chunk, and it can sit at any height: a floor, a roof, or a landing partway up a shaft.
- `flat-min-blocks` — *default `20`, hidden until enabled*  
  How many blocks a level patch needs before it counts. Small numbers pick up natural ledges; a proper floor is much bigger than that.
- `flat-color` — *default `rgba(60, 130, 255, 90)`, hidden until enabled*  
  Colour used for those patches.
- `method-unnatural` — *default `true`, hidden until enabled*  
  Blocks that do not generate underground: cobblestone, planks of any wood, torches, rails, ladders and crafting tables. None of it forms naturally down there, so a cluster of it is somebody's build.
- `unnatural-below-y` — *default `50`, hidden until enabled*  
  Only count those blocks below this height, where none of them belong.
- `method-redstone` — *default `true`, hidden until enabled*  
  Powered redstone: repeaters and comparators that are currently carrying a signal. Redstone only stays powered while something is driving it, so a live circuit underground is a base that is running right now rather than one somebody abandoned.
- `method-score` — *default `false`*  
  Weighted scoring: each signal in a chunk adds weighted points; flag if total >= min-score. Catches bases that are only mildly suspicious on any single signal but add up.
- `min-score` — *default `30`, hidden until enabled*  
  Total weighted score to flag a chunk.
- `min-column-height` — *default `25`, hidden until enabled*  
  Kelp/vine column height that counts as a farm .
- `entity-range` — *default `256`*  
  Max distance to react to a suspicious entity/velocity.

**Geology**

- `line-length` — *default `10`, hidden until enabled*  
  Min vertical run to count as a line.
- `isolation-radius` — *default `8`, hidden until enabled*  
  A line is only counted if no same block sits within this radius (natural rock is clustered).
- `detect-normal-deepslate` — *default `true`, hidden until enabled*  
  Look for ordinary deepslate placed where it shouldn't be. Deepslate only forms deep underground, so finding it up high usually means someone put it there.
- `deepslate-threshold` — *default `2`, hidden until enabled*  
  How many suspicious deepslate blocks (of the types ticked above) must be in a chunk before it's flagged. Lower = more sensitive, more false alarms.
- `detect-cobbled-deepslate` — *default `true`, hidden until enabled*  
  Look for cobbled deepslate (the cracked kind you get from mining it). It doesn't occur naturally, so a pile of it means player mining/building.
- `detect-rotated-deepslate` — *default `true`, hidden until enabled*  
  Look for deepslate turned on its side. Natural deepslate always stands upright, so sideways ones were placed by a player.
- `deepslate-min-y` — *default `16`, hidden until enabled*  
  Normal deepslate at/above this Y is suspicious (it's naturally below 0).
- `ignore-exposed` — *default `true`, hidden until enabled*  
  Ignore blocks touching air/fluid (natural exposure).
- `trial-chamber-skip` — *default `40`, hidden until enabled*  
  Skip a chunk with at least this many trial-chamber blocks.

**Render**

- `range` — *default `8`*  
  How far out to look for and show flagged chunks, measured in chunks around you. 0 = only the chunk you stand in, 8 = a 17x17 chunk area. Bigger = see more but heavier.
- `ignore-holey` — *default `false`*  
  Don't highlight a flagged chunk if it has an exposed vertical hole (cuts natural cave false positives).
- `require-min-evidence` — *default `false`*  
  Also require a chunk to hold at least 'sensitivity' evidence blocks (vines, kelp, or placed deepslate) before showing it. Filters out chunks that tripped on one weak signal.
- `loaded-ticks` — *default `false`*  
  Also flag chunks that stay loaded near you for a long time (persistent = base).
- `loaded-ticks-required` — *default `600`, hidden until enabled*  
  Ticks a chunk must stay loaded to flag.
- `render-y` — *default `64`*  
  Y level to draw the chunk box.
- `tracers` — *default `false`*  
  Draw a line from you to each flagged chunk so you can see the direction at a glance.
- `chat` — *default `true`*  
  Print a message in chat when a new suspicious chunk is found.
- `shape-mode` — *default `ShapeMode.Both`*  
  How the boxes are drawn: outline only, filled sides only, or both.
- `fill-color` — *default `rgba(0, 255, 255, 90)`*  
  The colour of the filled/shaded part of the box.
- `line-color` — *default `rgba(0, 255, 255, 255)`*  
  The colour of the box outline.
- `highlight-blocks` — *default `false`*  
  Instead of only a chunk box, colour each individual anomaly block (deepslate/cobbled/rotated) inside a flagged chunk.
- `highlight-color` — *default `rgba(255, 255, 0, 160)`, hidden until enabled*  
  The colour used when highlighting the individual suspicious blocks inside a chunk.

**Chunk scanner**

- `main-finder` — *default `true`*  
  Run the detection methods in the groups above. Untick it to run only the chunk scanner and the groups below.
- `chunk-scanner` — *default `false`*  
  Also run the chunk scanner: it marks chunks with signs of player activity, like patched-up shafts and stacked blocks that generation would not leave. With the advanced scanner and the world seed, it rebuilds what each chunk should look like and marks what differs. Runs alongside the methods above.
- `scanner-advanced-scanner` — *default `false`, hidden until enabled*  
  Rebuild each chunk's natural terrain, ores and decorations from the world seed and mark blocks that differ. Needs the seed.
- `scanner-seed` — *default `""`, hidden until enabled*  
  World seed for the advanced scanner.
- `scanner-stack-height` — *default `2`, hidden until enabled*  
  How tall a stack of out-of-place blocks has to be before it counts.
- `scanner-spread-radius` — *default `1`, hidden until enabled*  
  How many chunks around a find also get marked.
- `scanner-chunk-color` — *default `rgba(255, 255, 255, 96)`, hidden until enabled*  
  Colour of marked chunks.
- `scanner-tracers` — *default `true`, hidden until enabled*  
  Draw lines to marked areas.
- `scanner-sound` — *default `true`, hidden until enabled*  
  Play a sound with the popup when a chunk is marked.

**Sus chunks**

- `sus-chunks` — *default `true`*  
  Flag chunks where plants and blocks have piled up far past natural amounts, a sign somebody has been living or AFKing nearby and keeping the area loaded. This switch runs everything in the sus groups; the sus finder and better sus chunk have their own.
- `sus-chunk-delay` — *default `0.0`*  
  Hold each newly arrived chunk this long before scanning it. Flying somewhere new delivers chunks faster than they can be checked, and the queue starts dropping the oldest ones before they are ever looked at. A short delay lets the backlog clear first, so nothing is thrown away unscanned. 0 scans as fast as it can.
- `sus-zone-size` — *default `1`*  
  Group chunks into zones this many across before deciding anything. 1 keeps every chunk separate, which is the most precise. Higher merges neighbours into one find, so a base spread over several chunks reports once instead of lighting up a whole grid. 6 is the widest, which covers a large base without swallowing unrelated ground.
- `sus-custom-thresholds` — *default `false`*  
  Set each threshold by hand instead of letting the sensitivity slider work them out. Leave this off unless you want to fine-tune one particular detection.
- `types-preset` — *default `TypePreset.Custom`*  
  Quick way to pick what counts as suspicious. All = every type below. Growables = only plants that overgrow when a chunk stays loaded. Containers = storage and player-placed blocks. Custom = use the individual tickboxes.
- `sus-scan-rate` — *default `4`*  
  How many newly loaded chunks to analyse each tick. Lower this if the game stutters while flying or after an RTP; raise it to find things sooner.
- `kelp` — *default `true`, hidden until enabled*  
  Flag chunks with lots of kelp — usually an underwater kelp farm.
- `kelp-at-full-height` — *default `true`, hidden until enabled*  
  Flag kelp only when its columns have grown all the way to the ocean surface. Wild ocean kelp sits at random heights; a chunk kept loaded by a nearby base grows it all to max over time. The exception-amount is how many columns are allowed to still be short.
- `kelp-surface-y` — *default `62`, hidden until enabled*  
  Y a kelp column's top must reach to count as grown-to-max (ocean surface is 62).
- `natural-tolerance` — *default `2`*  
  Extra tolerance (added on top of sensitivity) for naturally-occurring types (kelp, bamboo, vines, cave growth, amethyst, etc.) so wild growth isn't flagged. Global like sensitivity, applied per-type at flag time: an excepted type won't trip a chunk on its own, but any OTHER type over its threshold still will (e.g. tolerable bamboo + a real kelp farm still flags on kelp).
- `vines` — *default `true`, hidden until enabled*  
  Flag chunks with long vine growth — often a hidden vine/XP farm.
- `cocoa` — *default `true`, hidden until enabled*  
  Flag chunks with many cocoa pods — a cocoa bean farm.
- `cave-vines` — *default `true`, hidden until enabled*  
  Flag chunks with lots of glow-berry cave vines — a cave-vine farm.
- `amethyst` — *default `true`, hidden until enabled*  
  Flag chunks with lots of amethyst — someone farming a geode.
- `rotated-deepslate` — *default `true`, hidden until enabled*  
  Deepslate placed on a horizontal axis — natural deepslate is always vertical, so this means someone placed it.
- `bamboo` — *default `true`, hidden until enabled*  
  Flag chunks with tall/dense bamboo — a bamboo farm.
- `bee-nest` — *default `true`, hidden until enabled*  
  Flag chunks with several bee nests/hives grouped together — a bee/honey farm.
- `dripstone` — *default `true`, hidden until enabled*  
  Pointed dripstone / dripstone blocks — dripstone farms.
- `sculk` — *default `true`, hidden until enabled*  
  Sculk sensors/catalysts/shriekers — deep-dark harvesting or XP setups.
- `sugar-cane` — *default `true`, hidden until enabled*  
  Flag chunks with lots of sugar cane — a sugar-cane farm.
- `containers` — *default `true`, hidden until enabled*  
  Chests/barrels/shulkers/furnaces packed into a chunk (storage density).
- `obsidian` — *default `false`, hidden until enabled*  
  Obsidian (bases/anchors/portals).
- `moss` — *default `true`, hidden until enabled*  
  Moss blocks/carpet (lush-cave harvest / bonemeal farms).
- `azalea` — *default `true`, hidden until enabled*  
  Azalea / flowering azalea (lush caves above ground = base garden).
- `glow-lichen` — *default `false`, hidden until enabled*  
  Flag chunks with lots of glow lichen — harvested lush caves / a base garden.
- `spore-blossom` — *default `true`, hidden until enabled*  
  Flag chunks with spore blossoms — a decorated lush-cave base above ground.
- `big-dripleaf` — *default `true`, hidden until enabled*  
  Flag chunks with big dripleaf plants — a lush-cave farm/base.
- `glow-ink` — *default `true`, hidden until enabled*  
  Dropped glow ink sacs piling up (glow squid farm).
- `egg` — *default `true`, hidden until enabled*  
  Dropped eggs of any colour (chicken farm) - uses half the sensitivity (stronger signal).
- `turtle-scute` — *default `true`, hidden until enabled*  
  Dropped turtle scutes (turtle farm).
- `armadillo-scute` — *default `true`, hidden until enabled*  
  Dropped armadillo scutes (armadillo farm).
- `goat-horn` — *default `true`, hidden until enabled*  
  Dropped goat horns (goat horn farm) - uses half the sensitivity, because a wild goat rarely loses one.
- `cactus` — *default `true`, hidden until enabled*  
  Cactus grown to full height — like sugar cane, it only stacks up when the chunk stays loaded, so tall cactus means someone is active nearby.
- `sweet-berries` — *default `true`, hidden until enabled*  
  Flag chunks where sweet-berry bushes have overgrown from long player presence.
- `sus-sensitivity` — *default `6`*  
  How many separate detections a place needs before it gets flagged, out of 20. 1 means a single hit is enough — noisy but misses nothing. 10 means it wants ten before it says anything. This is the only number most people need to touch.
- `covered-holes` — *default `false`*  
  Count plugged-up shafts as one of the signals for a suspicious chunk. This is a lighter, chunk-level version of hole-finder++ — that module marks each hole exactly, this one just adds them to the evidence here. Both can run at once.
- `sus-range` — *default `8`*  
  How far out to look for and show flagged chunks, measured in chunks around you. 0 = only the chunk you stand in, 8 = a 17x17 chunk area. Bigger = see more but heavier.
- `sus-chat` — *default `false`*  
  Print a chat message when a new chunk is flagged.

**Sus player traces**

- `active-chunk` — *default `false`*  
  Also mark chunks somebody else is holding open right now, which the server hands over much sooner than the ones it has to read from disk. The same check is in active-chunk-detector++, along with the other signs of a chunk being active at this moment. Your own teleports, and ground you only just left, are put down to you.
- `trace-within` — *default `0`, hidden until enabled*  
  A chunk that arrives this many milliseconds after coming into range counts as already open. 0 compares it with the other chunks in its row instead, which suits any server.
- `trace-group` — *default `4`, hidden until enabled*  
  How many quick chunks have to sit side by side before they are marked.
- `trace-color` — *default `rgba(90, 0, 160, 90)`, hidden until enabled*  
  Colour used for chunks flagged this way.

**Sus indirect**

- `long-loaded-chunks` — *default `false`*  
  Flag chunks players have spent a long time near, from the game's own per-chunk clock. Works in singleplayer and worlds you host; other servers never send this clock, so there it stays quiet.
- `inhabited-minutes` — *default `180`, hidden until enabled*  
  Minimum inhabited minutes to flag a chunk (180 = three hours).
- `weighted-scoring` — *default `false`*  
  Weighted scoring on top of the counts: vine length, amethyst cluster size and full beehives combined into one score.
- `weighted-min-score` — *default `6`, hidden until enabled*  
  Combined scanner score to flag a chunk.
- `sus-min-column-height` — *default `25`, hidden until enabled*  
  A vine/cave-vine/bamboo/sugar-cane/kelp column grown at least this tall flags the chunk. Runs alongside the per-type counts.
- `extreme-column-height` — *default `100`, hidden until enabled*  
  A column this long is 'extreme' overgrowth — the chunk is drawn in the extreme colour instead.
- `overgrowth-score` — *default `true`*  
  Also flag on a weighted overgrowth score (vines x0.5 + dripstone x0.75), not just column length or per-type counts.
- `base-lock` — *default `true`*  
  A chunk flagged this many times gets locked as a confirmed base and stays highlighted (in the locked colour) even if the growth stops matching.
- `lock-after` — *default `3`, hidden until enabled*  
  Times a chunk must be flagged before it locks as a base.
- `amethyst-from-packets` — *default `false`*  
  Also catch amethyst from live block-update packets, which reveals it even in chunks you never fully scan.
- `amethyst-packet-threshold` — *default `4`, hidden until enabled*  
  How many amethyst block-updates in a chunk before it flags.
- `score-unseen-chunks` — *default `false`*  
  Also score chunks from entity-spawn / sound / chunk-load packets, so a chunk can be flagged even when you can't see its blocks. Runs alongside the block counting.
- `entity-score` — *default `2`, hidden until enabled*  
  Points added per entity-spawn packet.
- `sound-score` — *default `1`, hidden until enabled*  
  Points added per sound packet.
- `score-decay-ticks` — *default `200`, hidden until enabled*  
  How often scores drop by 1 (0 = never).
- `only-unseen-chunks` — *default `true`, hidden until enabled*  
  Only score chunks that aren't loaded on your client. The point of indirect detection is finding activity you can't see, so chunks already rendering around you are skipped.
- `indirect-beam` — *default `true`, hidden until enabled*  
  Draw a vertical beam on chunks flagged this way, so you can spot them from a distance.
- `indirect-floor` — *default `false`, hidden until enabled*  
  Shade the whole chunk footprint on chunks flagged this way.
- `indirect-beam-color` — *default `rgba(255, 130, 0, 180)`, hidden until enabled*  
  Colour of the beam.
- `indirect-floor-color` — *default `rgba(255, 130, 0, 45)`, hidden until enabled*  
  Colour of the chunk shading.
- `flag-score` — *default `10`, hidden until enabled*  
  Score a chunk needs before it's flagged this way.

**Sus amethyst**

- `amethyst-min-clusters` — *default `8`, hidden until enabled*  
  How many amethyst blocks a chunk needs to flag on amethyst (used instead of the global sensitivity for this one type).
- `amethyst-include-budding` — *default `true`, hidden until enabled*  
  Count budding amethyst (the block that grows the crystals).
- `amethyst-include-block` — *default `false`, hidden until enabled*  
  Count plain amethyst blocks too (noisier — geodes are full of them).
- `amethyst-grown-only` — *default `false`, hidden until enabled*  
  Only count fully-grown clusters, ignoring the small/medium/large buds.
- `amethyst-require-deep` — *default `false`, hidden until enabled*  
  Only count amethyst below a Y line (surface geodes are natural; deep ones are usually farmed).
- `amethyst-max-y` — *default `0`, hidden until enabled*  
  Only count amethyst at or below this Y.
- `whole-geode-scan` — *default `false`*  
  Group connected amethyst into whole geodes instead of only counting blocks. Uses the same scanner as geode-finder++, so a chunk flags on the size of the geode in it rather than on how much amethyst happens to be scattered about.
- `geode-threshold` — *default `12`, hidden until enabled*  
  How many connected amethyst blocks make a geode worth flagging the chunk for.

**Sus render**

- `box-y` — *default `63`*  
  Height to draw the chunk box at. Defaults to sea level so boxes sit where you can actually see them.
- `sus-shape-mode` — *default `ShapeMode.Both`*  
  How the boxes are drawn: outline only, filled sides only, or both.
- `sus-fill-color` — *default `rgba(255, 200, 0, 40)`*  
  The colour of the filled/shaded part of the box.
- `sus-chunk-tracers` — *default `false`*  
  Draw a line from you to each flagged chunk.
- `amethyst-color` — *default `rgba(190, 120, 255, 90)`*  
  Colour used for chunks flagged because of amethyst, so a geode being farmed stands out from the other finds.
- `extreme-color` — *default `rgba(255, 40, 40, 200)`, hidden until enabled*  
  Colour for chunks with extreme overgrowth.
- `locked-color` — *default `rgba(255, 0, 255, 200)`, hidden until enabled*  
  Colour for chunks locked as confirmed bases.
- `sus-line-color` — *default `rgba(255, 200, 0, 220)`*  
  The colour of the box outline.

**Sus finder**

- `sus-finder` — *default `false`*  
  Also run the sus finder: it flags chunks where kelp, vines, bamboo, cocoa, bee nests or amethyst have grown, reading the server's light data to tell grown geodes from fresh ones, and can mark mined-out geode clusters. Runs alongside the main finder.
- `sus-method` — *default `OsMethod.Classic`, hidden until enabled*  
  Classic uses the growth signs below; Glow scan reads amethyst and the server's light data only.
- `sus-spread-radius` — *default `5`, hidden until enabled*  
  Simulation distance of the server, in chunks: how far from you plants keep growing. Chunks further out than this can only have grown while a player was near them.
- `sus-packet-sensitivity` — *default `6`, hidden until enabled*  
  How many signs a chunk needs before it is flagged.
- `sus-chunk-color` — *default `rgba(255, 4, 4, 96)`, hidden until enabled*  
  Colour of flagged chunks.
- `sus-tracers` — *default `true`, hidden until enabled*  
  Draw lines to flagged areas.
- `sus-detect-mined-clusters` — *default `false`, hidden until enabled*  
  Also mark geodes that have been mined out (budding amethyst left behind with the clusters gone).
- `sus-mined-color` — *default `rgba(166, 77, 255, 96)`, hidden until enabled*  
  Colour of mined-out geodes.
- `sus-growth-kelp` — *default `true`, hidden until enabled*  
  Count fully grown kelp. Classic method only.
- `sus-growth-cave-vines` — *default `true`, hidden until enabled*  
  Count grown cave vines. Classic method only.
- `sus-growth-vines` — *default `true`, hidden until enabled*  
  Count grown vines. Classic method only.
- `sus-growth-bamboo` — *default `true`, hidden until enabled*  
  Count grown bamboo. Classic method only.
- `sus-growth-cocoa` — *default `true`, hidden until enabled*  
  Count ripe cocoa. Classic method only.
- `sus-growth-bee-nests` — *default `true`, hidden until enabled*  
  Count bee nests full of honey. Classic method only.

**Better sus chunk**

- `better-sus-chunk` — *default `false`*  
  Also run better sus chunk: it works the other way round, marking the chunks where growth is not overdue, so someone has been near them recently. Runs alongside the main finder.
- `better-sim-distance` — *default `4`, hidden until enabled*  
  Simulation distance of the server, in chunks.
- `better-chunk-color` — *default `rgba(255, 0, 0, 255)`, hidden until enabled*  
  Colour of marked chunks.
- `better-min-flag` — *default `40`, hidden until enabled*  
  How much evidence a chunk needs before it is marked.
- `better-hole-filter` — *default `false`, hidden until enabled*  
  Skip lone marked chunks with no marked chunk within the hole distance.
- `better-hole-distance` — *default `2`, hidden until enabled*  
  How far, in chunks, the hole filter looks for a neighbour.
- `better-custom-evidence` — *default `false`, hidden until enabled*  
  Pick which kinds of growth count as evidence, instead of all of them.
- `better-count-kelp` — *default `true`, hidden until enabled*  
  Count kelp as evidence.
- `better-count-cave-vines` — *default `true`, hidden until enabled*  
  Count cave vines as evidence.
- `better-count-weeping-vines` — *default `true`, hidden until enabled*  
  Count weeping vines as evidence.
- `better-count-bamboo` — *default `true`, hidden until enabled*  
  Count bamboo as evidence.
- `better-count-sugar-cane` — *default `true`, hidden until enabled*  
  Count sugar cane as evidence.
- `better-count-cactus` — *default `true`, hidden until enabled*  
  Count cactus as evidence.
- `better-count-cocoa` — *default `true`, hidden until enabled*  
  Count cocoa as evidence.
- `better-count-sweet-berries` — *default `true`, hidden until enabled*  
  Count sweet berries as evidence.
- `better-count-nether-wart` — *default `true`, hidden until enabled*  
  Count nether wart as evidence.
- `better-count-crops` — *default `true`, hidden until enabled*  
  Count crops as evidence.
- `better-count-stems` — *default `true`, hidden until enabled*  
  Count stems as evidence.
- `better-count-amethyst` — *default `true`, hidden until enabled*  
  Count amethyst as evidence.
- `better-count-vines` — *default `true`, hidden until enabled*  
  Count vines as evidence.
- `better-count-leaves` — *default `true`, hidden until enabled*  
  Count leaves as evidence.
- `better-count-grass-dirt` — *default `true`, hidden until enabled*  
  Count grass & dirt as evidence.
- `better-count-propagules` — *default `true`, hidden until enabled*  
  Count mangrove propagules as evidence.
- `better-count-eyeblossoms` — *default `true`, hidden until enabled*  
  Count eyeblossoms as evidence.
- `better-count-snow` — *default `true`, hidden until enabled*  
  Count snow as evidence.
- `better-count-ice` — *default `true`, hidden until enabled*  
  Count ice as evidence.

**Was active**

- `was-active` — *default `true`*  
  Flag chunks somebody was at before you got there. For chunks that are active at this moment, use active-chunk-detector++.
- `has-grown` — *default `true`, hidden until enabled*  
  Flag chunks whose crops, cane, cactus, bamboo, kelp, vines or crystals have nearly all finished growing. Plants only grow while somebody is near, and wild ones generate at every size, so a patch where almost everything is full grown has had company for a long time.
- `min-grown` — *default `12`, hidden until enabled*  
  How many full-grown plants of one kind a chunk needs. At least seven in ten of that kind have to be full grown as well.
- `state-change` — *default `true`, hidden until enabled*  
  Remember each chunk as it leaves your view and compare it when it comes back. Crops, saplings, leaves, grass and vines only change while a player is near, so if they moved while you were away, somebody was there. Below the hiding height it also catches a chunk that was filled in last time and is real this time, or the other way round.
- `min-gap` — *default `60`, hidden until enabled*  
  How long you must have been away before a comparison counts, in seconds. Too short and you catch what your own visit left running.
- `min-change` — *default `3`, hidden until enabled*  
  How many growing blocks, or contents, have to have changed before it counts.
- `hidden-below-y` — *default `0`, hidden until enabled*  
  The height below which a server may be hiding the ground by filling it in solid. What it shows down there depends on how deep you are yourself, so visits are only compared when you were well above this height both times.
- `contents-change` — *default `true`, hidden until enabled*  
  Also compare how many containers and other block entities a chunk holds against the last time you were there. If things were added or taken away while you were gone, somebody was there. Uses min-gap and min-change above.
- `total-time-here` — *default `true`, hidden until enabled*  
  Flag chunks the game says players have spent a long time in. It is recorded per chunk and survives after they leave, so it points at where somebody actually lives rather than where they walked. Works in singleplayer and worlds you host; other servers never send this clock, so there it stays quiet.
- `minutes-spent` — *default `120`, hidden until enabled*  
  How many minutes of recorded presence a chunk needs.


### chunk-loader++

Keeps the server sending you chunks instead of letting them settle. Safe methods ask politely; the risky ones claim a position you aren't at and load far more ground.

**General**

- `rate` — *default `10`*  
  Ticks between each round of requests. Faster keeps more chunks alive but sends more packets; slower is quieter.
- `only-when-still` — *default `false`*  
  Pause while you're actually walking. Moving already makes the server stream chunks, so this saves traffic when it isn't needed.

**Safe Methods**

- `request-chunks` — *default `false`*  
  Tell the server a low view distance and then immediately the real one again. It answers by re-sending the true contents of everything that came back into range, which is how you get past a server that fills distant chunks with fake deepslate. Your own render distance never changes — the value is restored in the same tick, so nothing you see is affected and no frames are lost.
- `request-every` — *default `60`, hidden until enabled*  
  Rounds between each re-request. Every reload costs a burst of traffic, so keep this comfortably above the rate.
- `request-distance` — *default `2`, hidden until enabled*  
  The low value reported to the server during a request. Lower means more chunks get re-sent when the real value is reported again a moment later.
- `view-refresh` — *default `false`*  
  Ask the client to rebuild its terrain, which makes it request anything the server sent but never drew. Purely local — nothing is sent to the server at all, so this is the safest option here.
- `refresh-every` — *default `40`, hidden until enabled*  
  Rounds between each rebuild. Rebuilding is not free, so keep this well above the rate.

**Risky Methods**

- `enable-risky` — *default `false`*  
  Show the methods that claim a position you are not at. They load far more ground than the safe ones, and they are the only things here an anti-cheat has any reason to object to — a rubber-band or a kick is possible, occasionally on a false positive. The options stay hidden until you turn this on.
- `look-around (risky)` — *default `false`, hidden until enabled*  
  Sweep where you're looking. Servers that send chunks in the direction you face will keep feeding you the whole circle instead of one arc. This is just a normal look packet, so it's completely safe.
- `stay-active (risky)` — *default `false`, hidden until enabled*  
  Send an ordinary position update every round even when you haven't moved. Some servers stop streaming to players they think have gone idle; this keeps you counted as active.
- `ground-flip (risky)` — *default `false`, hidden until enabled*  
  Alternate the on-ground flag between rounds. Standing and falling run through different checks on the server, so flipping it makes both re-examine your position. Vanilla sends both states constantly.
- `micro-move (risky)` — *default `false`, hidden until enabled*  
  Add a hair of movement to each position so packets reporting no change aren't discarded. The distance is far too small to look like cheating.
- `height-ping (risky)` — *default `false`, hidden until enabled*  
  Tell the server you're high above the terrain, then correct straight back. From up there nothing blocks its view so it streams chunks to your full distance. This is the strongest method by far — and it's a position you aren't really at, which anti-cheats can read as flying. Expect the odd rubber-band, and a kick on strict servers.
- `above-y` — *default `320`, hidden until enabled*  
  The height to claim. It needs to clear the terrain around you to be worth anything.


### deep-activity++

Everything block-update based, each its own tick: hidden chunk activity below a Y line, raw update positions anywhere, and mining-rate / tunnel alerts.

**General**

- `sensitivity` — *default `3`*  
  How many separate detections a place needs before it gets flagged, out of 20. 1 means a single hit is enough — noisy but misses nothing. 10 means it wants ten before it says anything. This is the only number most people need to touch.
- `custom-thresholds` — *default `false`*  
  Set each threshold by hand instead of letting the sensitivity slider work them out. Leave this off unless you want to fine-tune one particular detection.
- `y-level` — *default `0`*  
  Only count block activity below this Y.
- `ignore-self` — *default `true`*  
  Ignore block changes you cause yourself, so your own mining doesn't flag the chunk you're standing in.
- `self-radius` — *default `6`, hidden until enabled*  
  Block changes closer than this to you count as yours and are ignored.
- `scan-zone-size` — *default `1`*  
  Group chunks into zones this many across before deciding anything. 1 keeps every chunk separate, which is the most precise. Higher merges neighbours into one find, so a base spread over several chunks reports once instead of lighting up a whole grid. 6 is the widest, which covers a large base without swallowing unrelated ground.
- `min-updates` — *default `3`, hidden until enabled*  
  Block updates in a chunk (below the Y level) before it's highlighted.
- `activity-window` — *default `60`*  
  How close together those updates have to come, in seconds. A few stray changes spread over your whole session are nothing; the same number inside a minute is somebody at work.
- `ignore-reveals` — *default `true`*  
  Ignore stone, deepslate, netherrack and end stone turning into something else, or something turning into them. Servers that hide the ground fill it with that rock and swap in the real blocks as you get close, which looks exactly like a lot of digging. Mining alerts still see somebody digging through it a block at a time.
- `ignore-natural` — *default `true`*  
  Ignore changes the world makes by itself: water and lava flowing, plants, crystals and dripstone growing, ice, snow, leaves and rusting copper.
- `dropped-items` — *default `true`*  
  Flag a chunk below the Y level when a pile of items is dropped there, ignoring the minimum. Only items that are still flying out count, not ones that were already on the ground when you came near.
- `ignore-after-load` — *default `3`*  
  Ignore a chunk's block updates for this long after it loads — skips the anti-xray reveal burst.
- `updates-per-second-cap` — *default `200`*  
  Max block updates counted per chunk per second — high so real farms count fully; only absurd bursts get capped.
- `forget-when-close` — *default `48`*  
  Clear a chunk's highlight once you're this close (it's rendered now). Mob clusters stay marked for as long as the mobs are there.
- `farm-guard` — *default `true`*  
  Stop processing a zone once it floods you with updates. Farms fire thousands of block changes a second, and handling every one is what makes the game stutter near them. The zone is still flagged — it just stops being re-counted.
- `updates-per-zone-cap` — *default `400`, hidden until enabled*  
  Updates from one zone in a single tick before it's treated as a farm and skipped.
- `popup` — *default `false`*  
  Show a popup on screen. Off by default — the chat line is usually enough and popups get intrusive when several chunks trip at once.
- `chat` — *default `true`*  
  Print a message in chat.
- `sound` — *default `true`*  
  Play a sound alert.

**Amethyst**

- `amethyst-highlight` — *default `false`*  
  Colour amethyst by how far it has grown. A geode nobody touches fills up with fully-grown clusters; one being harvested is stripped back to bare budding blocks, because the grown ones keep getting taken. That difference tells you somebody is working it.
- `show-budding` — *default `true`, hidden until enabled*  
  Include budding amethyst — the block crystals grow out of. It cannot be mined, so a geode down to bare budding blocks is a farmed one.
- `show-blocks` — *default `false`, hidden until enabled*  
  Include plain amethyst blocks too. Geodes are full of them, so this gets noisy.
- `amethyst-range` — *default `48`, hidden until enabled*  
  How far out to look for amethyst, in blocks.
- `amethyst-scan-ticks` — *default `40`, hidden until enabled*  
  Ticks between amethyst sweeps.
- `budding-color` — *default `rgba(255, 90, 220, 220)`, hidden until enabled*  
  Colour for budding amethyst.
- `small-color` — *default `rgba(120, 80, 200, 200)`, hidden until enabled*  
  Colour for a small bud — just started.
- `medium-color` — *default `rgba(160, 90, 230, 210)`, hidden until enabled*  
  Colour for a medium bud.
- `large-color` — *default `rgba(200, 110, 245, 220)`, hidden until enabled*  
  Colour for a large bud — nearly grown.
- `grown-color` — *default `rgba(240, 150, 255, 235)`, hidden until enabled*  
  Colour for a fully-grown cluster, the one worth breaking.
- `block-color` — *default `rgba(150, 110, 190, 120)`, hidden until enabled*  
  Colour for plain amethyst blocks.

**Mobs**

- `mob-cluster` — *default `true`*  
  Flag places where the same mob piles up far past natural numbers — an enderman swarm in the End, or a packed mob farm anywhere else. Works even when the farm itself is out of sight, because the mobs are still sent to you.
- `min-mobs` — *default `14`, hidden until enabled*  
  How many of one kind must be packed together before it counts.
- `cluster-radius` — *default `12`, hidden until enabled*  
  How close together they must be, in blocks.
- `mobs-at-any-height` — *default `true`, hidden until enabled*  
  Check for mob clusters at any height. Enderman farms in the End sit high up, so the usual below-Y rule would miss them.
- `mob-scan-ticks` — *default `40`, hidden until enabled*  
  Ticks between mob sweeps.

**Dropped Items**

- `drop-burst` — *default `15`*  
  How many items have to appear at once before it counts. A player breaking a stash drops a pile in one go; one or two items on their own are usually just a mob death or something that came in with the chunk.
- `drop-window-ticks` — *default `20`, hidden until enabled*  
  How long that pile has to land in, in ticks.
- `ignore-on-chunk-load` — *default `true`, hidden until enabled*  
  Ignore items that show up in the same moment a chunk loads. Those were already lying there — the server is just telling you about them now, and without this every chunk full of old drops looks like fresh activity.
- `load-grace-ticks` — *default `40`, hidden until enabled*  
  How long after a chunk arrives to keep ignoring its items.

**Lock**

- `base-lock` — *default `false`*  
  Once a zone has flagged several times it's almost certainly a base, not a passer-by. Lock it so it stays highlighted even after the activity stops and you move away.
- `lock-after` — *default `3`, hidden until enabled*  
  How many separate flags a zone needs before it locks.
- `locked-color` — *default `rgba(255, 60, 60, 90)`, hidden until enabled*  
  Colour used for locked zones.

**Raw Positions**

- `raw-positions` — *default `false`*  
  Box every individual block-update position (any Y), fading out over time. Shows distant players building/mining live.
- `raw-below-y-only` — *default `true`, hidden until enabled*  
  Only box raw positions that are below the Y level above. Turn off to see updates at any height.
- `fade-ticks` — *default `100`, hidden until enabled*  
  How long each position stays visible, in ticks.
- `update-box-color` — *default `rgba(0, 255, 255, 200)`, hidden until enabled*  
  Colour of the raw update boxes.

**Mining Alerts**

- `mining-alerts` — *default `false`*  
  Warn in chat when someone else is breaking blocks fast nearby.
- `breaks-per-window` — *default `6`, hidden until enabled*  
  How many blocks must break inside the window to warn.
- `mining-window-ticks` — *default `40`, hidden until enabled*  
  Length of the counting window, in ticks.
- `min-distance` — *default `6`, hidden until enabled*  
  Ignore breaks closer than this to you (your own mining).
- `mining-below-y-only` — *default `true`, hidden until enabled*  
  Only count breaks that happen below the Y level above. Without this, someone clearing trees on the surface trips the mining warning.
- `tunnel-shape` — *default `false`, hidden until enabled*  
  Only warn when the breaks form a long, narrow, flat run (a dug tunnel) rather than scattered digging or a vertical shaft.
- `min-tunnel-length` — *default `8`, hidden until enabled*  
  How long the run must be to count as a tunnel.

**Render**

- `render-distance` — *default `256`*  
  How far away (in blocks) things are still drawn.
- `line-color` — *default `rgba(255, 60, 60, 220)`*  
  Colour of the box outline.
- `fill-color` — *default `rgba(255, 60, 60, 45)`*  
  Colour of the filled part of the box.


### find-log++

Collects every find from every detection module into one list with coordinates, sorted by distance or by when it happened.

**Modes** — Distance, Recent

**General**

- `sort` — *default `Sort.Distance`*  
  Closest first when you are deciding where to walk, newest first when you are watching things happen.
- `rows` — *default `10`*  
  How many finds to list at once.
- `keep-for` — *default `30`*  
  Drop a find from the list after this many minutes. Set it high if you want a record of a whole session.
- `max-distance` — *default `0`*  
  Ignore finds further away than this, in blocks. 0 keeps everything however far it was.
- `ignore` — *default `empty`*  
  Skip finds whose text contains any of these. Useful for muting one noisy detector without turning it off.

**Panel**

- `panel` — *default `true`*  
  Show the list on screen.
- `x` — *default `6`, hidden until enabled*  
  Distance from the left of the screen.
- `y` — *default `200`, hidden until enabled*  
  Distance from the top of the screen.
- `show-source` — *default `true`, hidden until enabled*  
  Put the module that found it in front of each row.
- `show-age` — *default `true`, hidden until enabled*  
  Show how long ago each find happened.
- `background` — *default `rgba(0, 0, 0, 140)`, hidden until enabled*  
  Colour behind the list.
- `text-color` — *default `rgba(190, 235, 255, 255)`, hidden until enabled*  
  Colour of the rows.

**In World**

- `markers` — *default `false`*  
  Box every logged find in the world, so a whole session's discoveries stay visible at once even after each module has forgotten its own.
- `beams` — *default `false`, hidden until enabled*  
  Shoot a beam up from each one so you can see them over terrain.
- `marker-color` — *default `rgba(120, 220, 255, 90)`, hidden until enabled*  
  Colour of those markers.


### geode-finder++

Marks amethyst so you can tell a farmed geode from an untouched one — colour each crystal by how grown it is, or box the whole geode.

**Modes** — Crystals, Geode, Both

**Modes** — All, Bypass, Light, Glow_Scan

**General**

- `chunk-delay` — *default `0.0`*  
  Hold each newly arrived chunk this long before scanning it. Flying somewhere new delivers chunks faster than they can be checked, and the queue starts dropping the oldest ones before they are ever looked at. A short delay lets the backlog clear first, so nothing is thrown away unscanned. 0 scans as fast as it can.
- `mode` — *default `Mode.Crystals`*  
  Crystals colours every cluster by how grown it is, so you can read whether a geode is being harvested. Geode boxes the whole structure once it looks suspicious. Both does each at the same time.
- `chunk-range` — *default `8`*  
  How far out to keep showing geodes, in chunks.
- `scan-rate` — *default `4`*  
  How many newly loaded chunks to check each tick. Lower this if the game stutters while flying.
- `chat` — *default `false`*  
  Print a message the first time each geode is found.

**Crystals**

- `budding` — *default `true`*  
  Show budding amethyst — the block the crystals grow out of. It can't be mined, so a geode stripped down to bare budding blocks is one somebody farms.
- `amethyst-blocks` — *default `false`*  
  Show plain amethyst blocks too. Geodes are full of them, so this gets noisy.
- `budding-color` — *default `rgba(255, 90, 220, 220)`, hidden until enabled*  
  Colour for budding amethyst.
- `small-color` — *default `rgba(120, 80, 200, 200)`*  
  Colour for a small bud — just started growing.
- `medium-color` — *default `rgba(160, 90, 230, 210)`*  
  Colour for a medium bud.
- `large-color` — *default `rgba(200, 110, 245, 220)`*  
  Colour for a large bud — nearly grown.
- `grown-color` — *default `rgba(240, 150, 255, 235)`*  
  Colour for a fully-grown cluster, the one worth breaking.
- `block-color` — *default `rgba(150, 110, 190, 120)`, hidden until enabled*  
  Colour for plain amethyst blocks.
- `clean-clusters` — *default `false`*  
  Mark clusters that still have growing buds on them in their own colour. A cluster nobody has touched keeps its part-grown shards; one that gets harvested is snapped off the moment it matures, so leftover partial growth means that spot is being left alone.
- `clean-color` — *default `rgba(80, 255, 180, 230)`, hidden until enabled*  
  Colour for those untouched clusters.
- `stripped-geodes` — *default `false`*  
  Mark geodes with no budding amethyst left at all. Budding blocks cannot be mined with anything ordinary, so a geode without them has been deliberately cleared out — that is somebody working it, not natural.
- `stripped-color` — *default `rgba(180, 0, 0, 200)`, hidden until enabled*  
  Colour for a geode that has been stripped of its budding blocks.
- `anti-growth-esp-bypass` — *default `true`*  
  Keep showing amethyst the server has stopped sending. Some servers only send it while you are level with it or looking down at it, so it vanishes the moment you rise above. This remembers what was there and keeps drawing it rather than letting it blink out.
- `forget-on-update` — *default `true`*  
  Only drop a crystal or a dripstone tip when the server actually says it changed, instead of after a timer. The server has to send a block update when somebody breaks something — it cannot hide that and still keep your world correct — so a position that has had no update is still there, however long ago you saw it. Covers amethyst and dripstone both, and sends nothing, so there is no risk in it.
- `remember-for` — *default `120`, hidden until enabled*  
  How long to keep showing a find after the server stops sending it, in seconds. Only used when forget-on-update is off — with that on, a find is kept until the server says it changed, which needs no timer at all.

**Dripstone**

- `dripstone` — *default `false`*  
  Also mark pointed dripstone. Servers hide it the same way they hide amethyst, and a farmed cave gets its tips broken off constantly, so what is left tells you the same story. Uses the bypass above, so it stays visible once seen.
- `only-overgrown` — *default `true`, hidden until enabled*  
  Only mark dripstone that has grown longer than it naturally would. A stalactite only lengthens while its chunk stays loaded, so a long one means somebody has been holding that ground open — the same tell as overgrown kelp or sugar cane. Natural caves are full of short dripstone, so leave this on.
- `min-length` — *default `5`, hidden until enabled*  
  How many blocks long a stalactite or stalagmite must be to count. Natural growth rarely passes four without somebody keeping the chunk loaded.
- `dripstone-color` — *default `rgba(200, 160, 120, 200)`, hidden until enabled*  
  Colour used for dripstone.

**Geode**

- `pillar` — *default `false`*  
  Shoot a beam up from each geode so you can spot one from across the map instead of only when you are on top of it.
- `pillar-color` — *default `rgba(180, 100, 255, 90)`, hidden until enabled*  
  Colour of that beam.
- `toast` — *default `false`*  
  Raise a popup in the corner when a geode is found, with the cluster count and an amethyst icon. Quieter than a title across the middle of the screen.
- `group-whole-geodes` — *default `true`*  
  Group connected amethyst into whole geodes rather than counting loose blocks in a chunk. A geode is one connected lump, so this reports it as one find and gets its size right even when it straddles a chunk edge.
- `geode-threshold` — *default `12`, hidden until enabled*  
  How many connected amethyst blocks make a geode worth reporting.
- `scan-min-y` — *default `-58`*  
  Lowest height to scan for amethyst.
- `scan-max-y` — *default `30`*  
  Highest height to scan for amethyst.
- `amethyst-needed` — *default `1`*  
  How much amethyst a chunk needs before any of it is marked. At 1 a single crystal, bud or block is marked on its own — a lone cluster left behind is often the only sign a geode was there. Raise it to only see bigger finds.
- `only-suspicious` — *default `true`*  
  Only box geodes that look farmed rather than every one you pass. A natural geode is thick with grown clusters; a harvested one is mostly bare budding blocks, because the grown ones keep getting taken.
- `max-grown-percent` — *default `25`, hidden until enabled*  
  Below this share of fully-grown clusters, the geode is treated as harvested. Natural ones sit high; a farmed one is stripped down.
- `underground-only` — *default `false`*  
  Ignore geodes near the surface. Those get found by accident; a deep one somebody has been working is the interesting case.
- `below-y` — *default `20`, hidden until enabled*  
  What counts as underground.
- `tracers` — *default `false`*  
  Draw a line from you to each geode. Useful when a geode is behind terrain and the beam alone is hard to place.
- `tracer-color` — *default `rgba(180, 100, 255, 160)`, hidden until enabled*  
  Colour of those lines.
- `geode-color` — *default `rgba(255, 60, 255, 90)`*  
  Colour of the box drawn around a whole geode.

**Amethyst bypass**

- `amethyst-bypass` — *default `false`*  
  Box amethyst geodes that anti-xray hides. Bypass reads the blocks the server still sends, Light reads the light amethyst gives off, Glow scan clusters glowing cells, and All runs the three together.
- `bypass-method` — *default `AbMethod.Bypass`, hidden until enabled*  
  All runs every method at once and shows whatever any of them finds. Bypass reads the blocks the server still sends; Light reads the light amethyst gives off; Glow scan clusters glowing cells.
- `bypass-min-cells` — *default `12`, hidden until enabled*  
  Fewest glowing cells for the glow scan to call it a geode.
- `bypass-tracer` — *default `false`, hidden until enabled*  
  Draw a tracer to each geode found.


### hidden-player-detect++

Spots players moving around underground where you can't see them, by picking up the traces their movement leaves behind. Also finds hidden players from light data and chunks that keep ticking (player bypass), and works out who is vanished (anti vanish).

**Inventory**

- `confirm-threshold` — *default `3`*  
  Score needed to confirm a chunk.

**General**

- `chat` — *default `true`*  
  Print a message in chat.
- `color` — *default `rgba(255, 40, 40, 120)`*  
  Highlight colour.

**Player bypass**

- `player-bypass` — *default `false`*  
  Find hidden players from chunk light data and from chunks that keep ticking outside your simulation distance; flagged chunks are highlighted as columns. Can disconnect or RTP around on its own.
- `opacity` — *default `140`, hidden until enabled*  
  How strong the chunk highlights are (10-255).
- `tracers` — *default `false`, hidden until enabled*  
  Draw a line from your crosshair to each flagged area.
- `sens` — *default `5`, hidden until enabled*  
  How readily a chunk counts as a hidden player's (higher flags more).
- `sound` — *default `true`, hidden until enabled*  
  Play a sound when a hidden player is spotted.
- `show-coordinates` — *default `true`, hidden until enabled*  
  Include the coordinates in alerts.
- `disconnect-on-spotted` — *default `false`, hidden until enabled*  
  Leave the server as soon as a hidden player is spotted.
- `auto-rtp` — *default `false`, hidden until enabled*  
  Keep using /rtp, scanning each spot for a few seconds, until a hidden player turns up.
- `rtp-command` — *default `"rtp"`, hidden until enabled*  
  RTP command to send, without the slash.
- `rtp-scan-time` — *default `5`, hidden until enabled*  
  Seconds to scan each spot before the next RTP.
- `rtp-delay` — *default `6`, hidden until enabled*  
  Least seconds between RTPs.
- `rtp-max-timeout` — *default `10`, hidden until enabled*  
  Seconds to wait for an RTP to land before trying again.
- `rtp-max` — *default `100`, hidden until enabled*  
  Stop after this many RTPs (0 = never).
- `rtp-stop-on-suspect` — *default `false`, hidden until enabled*  
  Stop auto RTP on a weaker suspect hit as well, not only a clear one.
- `rtp-menu-item` — *default `""`, hidden until enabled*  
  If the RTP command opens a menu, the item to click in it, e.g. overworld.

**Anti vanish**

- `anti-vanish` — *default `false`*  
  Work out which players are vanished on DonutSMP from tab-list changes, chat, sounds, block changes, particles and entity traces, and tell you who and why. Uses the DonutSMP staff list in staff-detector++ when it is on.
- `vanish-list` — *default `true`, hidden until enabled*  
  Show an on-screen list of who is vanished and why: up to four rows, alerts in red.
- `vanish-list-x` — *default `4`, hidden until enabled*  
  List position from the left of the screen.
- `vanish-list-y` — *default `40`, hidden until enabled*  
  List position from the top of the screen.

**Vanished Staff**

- `containers-opening` — *default `true`*  
  Watch for chests and doors opening near you with nobody visible to have opened them. The server has to send the opening animation so your client can draw it, and it carries the exact position — so an invisible staff member rifling through a chest announces where they are standing.
- `unexplained-sounds` — *default `true`*  
  Watch for player noises — footsteps, doors, containers, breaking blocks — arriving from places where nobody is visible. A spectator makes no sound, but staff watching in survival do, and the sound carries a position even when the player does not.
- `attribute-radius` — *default `24`*  
  How close a visible player has to be for a nearby signal to be put down to them. Anything happening further than this from every player you can see is unexplained, and that is the whole basis of this group.
- `unseen-entities` — *default `false`*  
  Watch the entity numbers the server hands out. They climb steadily, so a jump means entities were created near you that you were never shown — which is what happens when somebody hidden moves into range.
- `min-gap` — *default `40`, hidden until enabled*  
  How big a jump in those numbers has to be before it counts. Small gaps happen naturally from arrows and dropped items.
- `chunks-held-open` — *default `true`*  
  Watch for ground staying loaded with nobody visible near it. A spectator still holds chunks open exactly like a normal player, and that is the one thing vanishing cannot hide — it is the strongest signal here.
- `report-vanished` — *default `true`*  
  Say in chat when one of these trips.


### hole-finder++

Finds shafts someone dug and then plugged behind them, and marks the exact block that caps each one.

**Modes** — Holes, All, Holes_Tunnels, Holes_Stairs, Tunnels_Stairs, Tunnels, Stairs

**General**

- `chunk-delay` — *default `0.0`*  
  Hold each newly arrived chunk this long before scanning it. Flying somewhere new delivers chunks faster than they can be checked, and the queue starts dropping the oldest ones before they are ever looked at. A short delay lets the backlog clear first, so nothing is thrown away unscanned. 0 scans as fast as it can.
- `sensitivity` — *default `5`*  
  How many covered holes a chunk needs before they're shown, out of 20. This also sets how deep a shaft has to be: five blocks at 1, twenty at 20. Low catches shallow plugs and single holes, high only reports serious dug-out shafts.
- `chunk-range` — *default `16`*  
  How far out to keep showing holes, in chunks.
- `scan-rate` — *default `4`*  
  How many newly loaded chunks to check each tick. Lower this if the game stutters while flying.
- `max-width` — *default `3`*  
  Widest tunnel to treat as dug rather than natural. 3 covers everything people actually make: 1x1 ladder shafts, 2x1 and 3x1 corridors, and 3x3 rooms. Raise it for wider excavations, lower it to only catch tight shafts.
- `surface-cap-y` — *default `50`*  
  Above this height, a cap with open sky over it still counts — that is what a hole plugged flush with the ground looks like. Below it, a block with air above is just something sitting inside a shaft that is already open, so it is ignored.
- `obscure-fills` — *default `true`*  
  Also count caps made of blocks that never form underground — planks, wool, concrete, terracotta, glass, bricks, copper, quartz and the rest. None of it generates down there, so a single one sealing a shaft is somebody's doing whatever the depth or shape. People plug a hole with whatever is in their hotbar, and it is usually not cobblestone.
- `stairs` — *default `true`*  
  Also catch shafts that shift a little on the way down, like a spiral or a staircase. Off, a shaft has to keep exactly the same shape all the way.
- `chat` — *default `false`*  
  Print a message the first time each chunk's holes are found.

**Sealed Pockets**

- `sealed-pockets` — *default `false`*  
  Find air that has been walled in completely — blocks on every side including above and below. Nothing in the world generates like that, so a sealed pocket is somebody hiding something: a buried chest, a covered entrance, or a stash sealed behind stone.
- `max-height` — *default `2`, hidden until enabled*  
  Tallest pocket to count, in blocks. One or two is the giveaway — anything taller is usually just a cave.
- `pocket-min-y` — *default `-64`, hidden until enabled*  
  Ignore pockets above this height. Sealed air near the surface is usually part of a build rather than something hidden.
- `pocket-color` — *default `rgba(255, 220, 0, 220)`, hidden until enabled*  
  Colour used for sealed pockets.

**Render**

- `fill-color` — *default `rgba(40, 90, 255, 90)`*  
  Colour of the filled faces on each capping block.
- `line-color` — *default `rgba(60, 120, 255, 230)`*  
  Colour of the outline on each capping block.
- `shape-mode` — *default `ShapeMode.Both`*  
  Outline only, filled sides only, or both.
- `tracers` — *default `false`*  
  Draw a line from you to each hole.

**Hole ESP**

- `hole-esp` — *default `false`*  
  Box player-dug vertical holes (1x1 and 3x1 shafts), tunnels and staircases in the chunks around you, scanned a few at a time and further ahead while you fly.
- `detection` — *default `HeSMode.Holes`, hidden until enabled*  
  What to look for: holes, tunnels, staircases, or a mix.
- `scan-radius` — *default `8`, hidden until enabled*  
  Chunks around you to scan.
- `chunks-tick` — *default `64`, hidden until enabled*  
  Most chunks to start scanning each tick.
- `scan-budget-ms` — *default `3`, hidden until enabled*  
  Milliseconds a tick the scan may use.
- `only-air-blocks` — *default `true`, hidden until enabled*  
  Only count air as open space in tunnels and stairs, not grass, water and the like.
- `min-y-offset` — *default `0`, hidden until enabled*  
  Skip this many blocks up from the bottom of the world.
- `max-y-offset` — *default `0`, hidden until enabled*  
  Skip this many blocks down from the top of the world.
- `min-hole-depth` — *default `4`, hidden until enabled*  
  Shortest vertical hole to box.
- `min-tunnel-length` — *default `3`, hidden until enabled*  
  Shortest tunnel to box.
- `min-tunnel-height` — *default `2`, hidden until enabled*  
  Lowest tunnel to box.
- `max-tunnel-height` — *default `3`, hidden until enabled*  
  Tallest tunnel to box.
- `min-stair-length` — *default `3`, hidden until enabled*  
  Fewest steps for a staircase.
- `min-stair-height` — *default `3`, hidden until enabled*  
  Lowest headroom over a staircase.
- `max-stair-height` — *default `5`, hidden until enabled*  
  Most headroom over a staircase.
- `fill` — *default `true`, hidden until enabled*  
  Fill the boxes.
- `outline` — *default `true`, hidden until enabled*  
  Outline the boxes.
- `line-width` — *default `1.5`, hidden until enabled*  
  Outline thickness. 1.5 and below is the normal thin line.
- `1x1-line` — *default `rgba(255, 255, 255, 76)`, hidden until enabled*  
  Outline colour of 1x1 holes.
- `1x1-fill` — *default `rgba(255, 255, 255, 79)`, hidden until enabled*  
  Fill colour of 1x1 holes.
- `3x1-line` — *default `rgba(102, 102, 102, 38)`, hidden until enabled*  
  Outline colour of 3x1 holes.
- `3x1-fill` — *default `rgba(102, 102, 102, 38)`, hidden until enabled*  
  Fill colour of 3x1 holes.
- `tunnel-line` — *default `rgba(0, 0, 255, 95)`, hidden until enabled*  
  Outline colour of tunnels.
- `tunnel-fill` — *default `rgba(0, 0, 255, 30)`, hidden until enabled*  
  Fill colour of tunnels.
- `stair-line` — *default `rgba(255, 0, 255, 95)`, hidden until enabled*  
  Outline colour of staircases.
- `stair-fill` — *default `rgba(255, 0, 255, 30)`, hidden until enabled*  
  Fill colour of staircases.


### hopper-debug++

Finds hoppers and reads the signal strength around them, which gives away sorting systems and hidden storage.

**General**

- `scan-radius` — *default `6`*  
  Chunk scan radius.
- `max-y` — *default `0`*  
  Maximum Y level to scan.
- `min-hoppers` — *default `1`*  
  Minimum hoppers to flag a chunk.
- `chunks-per-tick` — *default `3`*  
  Chunks scanned per tick.
- `under-deepslate` — *default `false`*  
  Only count hoppers with deepslate above.
- `min-deepslate` — *default `2`, hidden until enabled*  
  Minimum deepslate blocks above.
- `signal-detect` — *default `false`*  
  Also watch hopper comparator signals and flag ones that CHANGE (active item flow = a running farm).
- `signal-delta` — *default `1`, hidden until enabled*  
  How much a hopper's signal must change to flag it.

**Render**

- `chunk-y-level` — *default `55.0`*  
  Y level for chunk mark.
- `color` — *default `rgba(255, 140, 0, 120)`*  
  Highlight colour.


### light-debug++

Everything to do with light in one place: lit blocks and light sources, where mobs can spawn, and a base finder (dark-chunks) that flags chunks with any block light deep underground — a lit, carved-out space where the ground should be pitch black.

**Modes** — Block, Sky, Total

**General**

- `light-type` — *default `LightMode.Block`*  
  Block = placed light sources (torches/lava). Sky = daylight exposure. Total = the higher of the two.
- `min-light` — *default `1`*  
  Only highlight blocks at/above this light level (0 shows everything with any light).
- `light-sources` — *default `false`*  
  Also box blocks that EMIT light (torches, lava, glowstone) for base finding.
- `floor-only` — *default `true`*  
  Only highlight lit air on top of a solid block (lit floors) — much cleaner than filling the whole volume.
- `horizontal-radius` — *default `24`*  
  How far out sideways to scan (blocks).
- `vertical-radius` — *default `8`*  
  How far up/down to scan (blocks).
- `scan-ticks` — *default `20`*  
  Ticks between rescans.

**Render**

- `fill-alpha` — *default `70`*  
  Highlight transparency.
- `shape-mode` — *default `ShapeMode.Both`*  
  How boxes are drawn: outline only, filled sides only, or both.

**Spawn Overlay**

- `spawn-overlay` — *default `false`*  
  Draw a cross on every block a mob could spawn on. Red = spawns any time (no sky light), yellow = only at night.
- `spawn-radius` — *default `12`, hidden until enabled*  
  How far around you to check for spawn spots.
- `spawn-max-light` — *default `0`, hidden until enabled*  
  A block counts as spawnable if its light level is at or below this. 0 = only fully dark blocks (vanilla spawning rule).
- `spawn-boxes` — *default `false`, hidden until enabled*  
  Draw a flat box on each spawnable block instead of a cross (easier to see when spawn-proofing).
- `always-color` — *default `rgba(255, 50, 50, 200)`, hidden until enabled*  
  Colour for spots that spawn mobs any time of day.
- `night-color` — *default `rgba(255, 220, 60, 200)`, hidden until enabled*  
  Colour for spots that only spawn mobs at night.

**Dark Chunks**

- `dark-chunks` — *default `false`*  
  While you're above the Y line, flag whole chunks below it that contain ANY block light — a carved, lit space underground usually means a base.
- `scan-below-y` — *default `0`, hidden until enabled*  
  Only look at blocks below this Y for hidden light.
- `dark-sensitivity` — *default `1`, hidden until enabled*  
  How faint a light counts. 1 = catch everything, higher = only brighter sources.
- `dark-color` — *default `rgba(255, 160, 0, 200)`, hidden until enabled*  
  Colour used for flagged dark chunks.
- `dark-shape-mode` — *default `ShapeMode.Both`, hidden until enabled*  
  Draw flagged chunks as lines, a filled square, or both.
- `dark-fill-alpha` — *default `40`, hidden until enabled*  
  How solid the filled square is.
- `dark-custom-height` — *default `false`, hidden until enabled*  
  Draw the squares at a height you pick instead of at scan-below-y, so you can see them from the surface.
- `dark-outline-y` — *default `63`, hidden until enabled*  
  The Y level the squares are drawn at.
- `dark-scan-detail` — *default `2`, hidden until enabled*  
  Check every block (1), or only every 2nd, 3rd or 4th. 1 is the slowest and most thorough; higher is faster but can miss tiny rooms.

**Underground light**

- `underground-light` — *default `false`*  
  Box every block lit by artificial light underground around you, brighter for stronger light, skipping the faint glow around natural light sources.
- `underground-radius` — *default `8`, hidden until enabled*  
  Chunks around you to scan.
- `underground-min-light` — *default `5`, hidden until enabled*  
  Weakest light level to box.
- `underground-denoise` — *default `true`, hidden until enabled*  
  Skip the faint edges of each light pool so only real sources stand out.
- `underground-color` — *default `rgba(255, 204, 0, 128)`, hidden until enabled*  
  Colour of the dimmest boxes; stronger light fades toward white.


### logout-spots++

Marks where other players log out.

**General**

- `chat` — *default `true`*  
  Print a chat message on a new find.
- `color` — *default `rgba(255, 0, 255, 90)`*  
  Highlight colour.


### ocean-monument-finder++

Detects nearby ocean monuments by spotting guardian entities (their only habitat).

**General**

- `scan-radius` — *default `128`*  
  How far out to scan, in chunks.
- `color` — *default `rgba(0, 180, 255, 200)`*  
  Highlight colour.


### ore-sim++

Predicts where ores are from the world seed, accurate to vanilla generation. Enter a seed or let it detect one.

**Modes** — ON_LOAD, RECHECK, OFF

**General**

- `mc-version` — *default `OreVersion.CURRENT`*  
  Which Minecraft version's ore generation to simulate. Current = the running game (1.21.x), registry-accurate like Nora/Rejects. Older versions restore the cross-version pick; validate them in singleplayer.
- `use-server-registry` — *default `false`, hidden until enabled*  
  Off (default): rebuild vanilla ore generation locally on the client, so Current stays seed-exact even on servers that don't share worldgen data (DonutSMP etc.). On: read the server's synced registry instead (only useful on modded servers with custom ore placement).
- `auto-seed` — *default `true`*  
  Use the current singleplayer world's seed automatically. Off = type a seed (for servers).
- `seed` — *default `""`, hidden until enabled*  
  World seed (numbers or text). Used when auto-seed is off.
- `chunk-range` — *default `5`*  
  Range of chunks to render around you.
- `air-check-mode` — *default `AirCheck.RECHECK`*  
  Checks for air at simulated ore positions to drop exposed ones.
- `recheck-interval` — *default `200`, hidden until enabled*  
  Ticks between line-of-sight rechecks. On these, a box on a block you can actually see (in your FOV, with an exposed face and no obstruction) that isn't ore gets removed. Mined ores clear every tick regardless. 20 ticks = 1s.
- `baritone` — *default `false`*  
  Expose the simulated ore positions as Baritone mining goals so #mine / Baritone can path to them. Requires Baritone (built into Meteor).
- `glow` — *default `0`*  
  How strongly each find glows through terrain. 0 is off; higher makes the outline brighter and more solid so it stands out at distance.

**Render**

- `color-by-ore` — *default `true`*  
  Color-code each box by ore type (diamond cyan, gold yellow, redstone red, etc.). Off = use the single fill/line colors below for every ore.
- `shape-mode` — *default `ShapeMode.Lines`*  
  Draw outlines, filled sides, or both.
- `fill-opacity` — *default `40`, hidden until enabled*  
  Fill opacity used when color-by-ore is on (and shape-mode includes sides).
- `fill-color` — *default `rgba(255, 255, 255, 40)`, hidden until enabled*  
  Box fill color (used when color-by-ore is off).
- `line-color` — *default `rgba(255, 255, 255, 200)`, hidden until enabled*  
  Box outline color (used when color-by-ore is off).


### ore-spotter++

X-ray that highlights ores through terrain, kept smooth so it doesn't stutter as you move. Also has a netherite finder.

**Modes** — Dots, Cubes, Pulses

**General**

- `chunk-range` — *default `4`*  
  Chunks around you to keep ore results for. Scanning happens once per chunk as it loads; this only controls how far results are kept/rendered.

**Render**

- `color-by-ore` — *default `true`*  
  Color-code each box by ore type. Off = use the single fill/line colors below.
- `shape-mode` — *default `ShapeMode.Lines`*  
  Draw outlines, filled sides, or both.
- `fill-opacity` — *default `40`, hidden until enabled*  
  Fill opacity used when color-by-ore is on.
- `fill-color` — *default `rgba(255, 255, 255, 40)`, hidden until enabled*  
  Box fill color (used when color-by-ore is off).
- `line-color` — *default `rgba(255, 255, 255, 200)`, hidden until enabled*  
  Box outline color (used when color-by-ore is off).
- `glow` — *default `0`*  
  How strongly each ore glows through terrain. 0 is off; higher makes the halo brighter and easier to pick out at a distance.

**Alerts**

- `popup` — *default `true`*  
  Put a title on screen when new ore turns up, naming what and how much. A vein arriving at once is one popup, not one per block.
- `sound` — *default `true`*  
  Play a chime when new ore turns up.
- `volume` — *default `1.5`, hidden until enabled*  
  How loud that chime is.
- `chat` — *default `false`*  
  Also note each batch of new ore in chat, with where it is.
- `debris-nether-only` — *default `true`*  
  When ancient debris is the only ore switched on, only run in the Nether. Debris does not generate anywhere else, so outside it there is nothing to find and no reason to spend time scanning.

**Netherite finder**

- `main-finder` — *default `true`*  
  Run the ore highlighting in the groups above. Untick it to run only the netherite finder below.
- `netherite-finder` — *default `false`*  
  Also run the netherite finder: in the Nether it boxes the chunk sections where the server's chunk data shows ancient debris hidden inside the stone, with tracers to the nearest ones. Runs alongside the ore highlighting above.
- `netherite-color` — *default `rgba(255, 122, 0, 255)`, hidden until enabled*  
  Colour of nearby sections.
- `netherite-far-color` — *default `rgba(77, 163, 255, 255)`, hidden until enabled*  
  Colour of far sections; the boxes fade from the near colour to this one.
- `netherite-fade-distance` — *default `192`, hidden until enabled*  
  Distance over which the colour fades from near to far.
- `netherite-range` — *default `512`, hidden until enabled*  
  How far away sections are drawn.
- `netherite-tracers` — *default `true`, hidden until enabled*  
  Draw tracers to the nearest sections.
- `netherite-tracer-count` — *default `3`, hidden until enabled*  
  How many of the nearest sections get a tracer.
- `netherite-advanced-finder (risky)` — *default `false`, hidden until enabled*  
  Probe the blocks of each section with block-break packets so the server reveals exactly which ones are ancient debris. Sends a lot of packets and anti-cheats can notice it.
- `netherite-show-probes` — *default `true`, hidden until enabled*  
  Show the probes as they go out.
- `netherite-probe-style` — *default `NfProbeStyle.Dots`, hidden until enabled*  
  How the probes look.
- `netherite-missing-from` — *default `60`, hidden until enabled*  
  Mark a section as missing debris once this much of it has been probed without finding any.
- `netherite-chat` — *default `false`, hidden until enabled*  
  Say in chat when new hidden-debris sections are found, with the nearest one's coordinates.


### particle-esp++

Highlights particles spawning underground while you're above ground (someone is down there).

**Modes** — Custom, ByParticleType

**General**

- `particles-below-y` — *default `0`*  
  Only care about particles that spawn at or below this Y. Default 0 = underground only.
- `only-above-y` — *default `3`*  
  Only run while YOU are above this Y, so your own underground particles don't trigger it. Default 3.
- `lifetime` — *default `200`*  
  How many ticks a spotted particle stays highlighted before fading out.
- `max-tracked` — *default `400`*  
  Safety cap on how many particle spots are kept at once.

**Filters**

- `merge-close` — *default `true`*  
  Group particles that spawn near each other into one box instead of many overlapping ones.
- `merge-radius` — *default `2.0`, hidden until enabled*  
  How close (in blocks) two particles must be to count as the same spot.
- `min-particles` — *default `3`*  
  How many particles must pile up at a spot before it's shown. 1 = show every single one.
- `ignore-near-me` — *default `true`*  
  Ignore particles right next to you (your own blocks/effects).
- `ignore-radius` — *default `8.0`, hidden until enabled*  
  How close counts as 'near me' (blocks).
- `max-distance` — *default `256.0`*  
  Don't track particles further away than this (blocks).

**Render**

- `box` — *default `true`*  
  Draw a box on each particle spot.
- `block-shape` — *default `true`, hidden until enabled*  
  Fill the whole block the particles came from instead of drawing a small box floating at the exact point. A solid block is far easier to pick out through terrain, and it tells you which block to actually go and break.
- `box-size` — *default `0.6`, hidden until enabled*  
  How big each box is, in blocks. Only used when block-shape is off.
- `grow-with-count` — *default `true`, hidden until enabled*  
  Make the box bigger the more particles pile up at that spot. Only used when block-shape is off.
- `shape-mode` — *default `ShapeMode.Both`, hidden until enabled*  
  Outline only, filled sides only, or both.
- `tracers` — *default `false`*  
  Draw a line from you to each particle spot.
- `fade-out` — *default `true`*  
  Fade the highlight as the spot gets older.
- `color-mode` — *default `ColorMode.ByParticleType`*  
  Custom = one colour you pick. By-particle-type = each particle type gets its own colour, guessed from what that particle actually looks like (flame = orange, smoke = grey, etc).
- `color` — *default `rgba(0, 255, 200, 220)`, hidden until enabled*  
  The colour used when colour-mode is Custom.
- `real-color-blend` — *default `60`, hidden until enabled*  
  For particles that carry a real colour in the packet (redstone dust, potion effects...), how much of that real colour to use. 100 = the particle's actual colour, 0 = ignore it and use the hand-picked colour for that type. In between = a mix. Types whose real colour is already exactly right (dust, potion effects) always use it fully.
- `fill-alpha` — *default `50`*  
  How see-through the filled part of the box is.

**Notifications**

- `chat` — *default `false`*  
  Print a chat message when a new particle spot is found.
- `notify-cooldown` — *default `60`, hidden until enabled*  
  Seconds before the same area can notify again (stops chat spam).
- `sound` — *default `false`*  
  Play a ping on a new particle spot.


### player-detector++

Popup / sound / chat when another player renders near you, plus detection actions: switch modules, panic pay, Discord webhook or disconnect when anyone appears in your world.

**Modes** — Chat, Toast, Both

**General**

- `alert-cooldown` — *default `30`*  
  Don't alert on the same player again for this many seconds. Without it, somebody walking in and out of range — or an entity flickering as you cross a chunk boundary — sets off a fresh alert every time.
- `real-players-only` — *default `true`*  
  Only count entities that also appear in the server's player list. NPCs, shop holograms and other fake players look identical to real ones in the world, and they are the usual reason this module cries wolf.
- `range` — *default `128`*  
  Alert when a player is within this many blocks.
- `whitelist` — *default `empty`*  
  Player names to ignore (case-insensitive).
- `popup` — *default `true`*  
  Show an on-screen title popup.
- `chat` — *default `true`*  
  Send a chat message.
- `volume` — *default `1.0`*  
  How loud the alert sound is (0.1 = quiet, 1.0 = full).
- `highlight-chunks` — *default `false`*  
  Box the chunk each nearby player is standing in.
- `fill-chunk` — *default `true`, hidden until enabled*  
  Fill the player's chunk box instead of just outlining it.
- `chunk-color` — *default `rgba(255, 60, 60, 180)`, hidden until enabled*  
  Colour of the player's chunk box.
- `sound` — *default `true`*  
  Play an alert sound.

**Detection actions**

- `detection-actions` — *default `false`*  
  Act the moment the set of other players in your world changes (anyone the server sends you, at any distance): chat or toast, switch modules, panic pay, Discord webhook, disconnect.
- `modules-to-toggle` — *default `""`, hidden until enabled*  
  Modules to switch on or off when a player shows up, separated by commas (module names as Meteor shows them).
- `disconnect` — *default `true`, hidden until enabled*  
  Leave the server half a second after a player shows up.
- `notification-mode` — *default `PdNotificationMode.Both`, hidden until enabled*  
  Tell you in chat, with a toast, or both.
- `toggle-on-detect` — *default `true`, hidden until enabled*  
  Turn player-detector++ off after the first detection.
- `user-whitelist` — *default `""`, hidden until enabled*  
  Names that never count, separated by commas.
- `webhook` — *default `false`, hidden until enabled*  
  Post an alert to a Discord webhook when a player shows up.
- `webhook-url` — *default `""`, hidden until enabled*  
  The Discord webhook URL to post to.
- `self-ping` — *default `false`, hidden until enabled*  
  Mention you in the webhook post.
- `discord-id` — *default `""`, hidden until enabled*  
  Your Discord user ID, for the mention.
- `enable-panic-pay` — *default `false`, hidden until enabled*  
  Pay a set amount to a set player the moment someone shows up.
- `target-player` — *default `""`, hidden until enabled*  
  Who panic pay pays.
- `amount` — *default `""`, hidden until enabled*  
  How much panic pay sends.


### rare-finder++

Highlights genuinely rare things — on the ground, in item frames, or placed as blocks — and can beam them so you spot them from far off.

**General**

- `find-dropped` — *default `true`*  
  Highlight rare items lying on the ground.
- `find-placed` — *default `true`*  
  Also find rare blocks standing in the world — a beacon someone built, a sponge wall, heads on display, a monster spawner, a shulker box left in a hole. These never appear as dropped items, so without this they're invisible. Each loaded chunk is checked once as it arrives, so this costs nothing while you stand still.
- `placed-range` — *default `64`, hidden until enabled*  
  How far out to look for placed rare blocks, in blocks.
- `placed-color` — *default `rgba(255, 160, 0, 255)`, hidden until enabled*  
  Colour used for placed rare blocks.
- `find-framed` — *default `true`*  
  Highlight rare items displayed in item frames — people put their best gear on show.
- `scan-ticks` — *default `20`*  
  Ticks between sweeps for dropped and framed items. Placed blocks do not use this; they are checked as their chunk arrives and whenever a block in it changes.
- `rare-items` — *default `dragon_egg, dragon_head, elytra, nether_star, beacon, conduit, heart_of_the_sea, enchanted_golden_apple, trident, mace, heavy_core, wither_skeleton_skull, skeleton_skull, zombie_head, creeper_head, piglin_head, player_head, netherite_ingot, netherite_scrap, netherite_block, netherite_upgrade_smithing_template, netherite_helmet, netherite_chestplate, netherite_leggings, netherite_boots, netherite_sword, netherite_pickaxe, netherite_axe, netherite_shovel, netherite_hoe, music_disc_pigstep, disc_fragment_5, sponge, wet_sponge, spawner, shulker_box, white_shulker_box, orange_shulker_box, magenta_shulker_box, light_blue_shulker_box, yellow_shulker_box, lime_shulker_box, pink_shulker_box, gray_shulker_box, light_gray_shulker_box, cyan_shulker_box, purple_shulker_box, blue_shulker_box, brown_shulker_box, green_shulker_box, red_shulker_box, black_shulker_box`*  
  Everything worth flagging — one list for the lot, and only things that are genuinely hard to come by. Anything here is reported whether it is lying on the ground, hanging in an item frame, or standing as a block in the world. Everyday blocks such as chests, furnaces and anvils are left out on purpose, since every base and village is full of them; ores are left to ore-spotter++.

**Alerts**

- `chat` — *default `true`*  
  Log each new find in chat with where it is — dropped, framed and placed alike.
- `popup` — *default `true`*  
  Throw a title on screen when something turns up, whether it is on the ground, in a frame or placed as a block. Several at once share one title.
- `sound` — *default `true`*  
  Play a sound when something turns up, for all three kinds of find.
- `volume` — *default `2.0`, hidden until enabled*  
  How loud that sound is.

**Render**

- `beacon` — *default `false`*  
  Shoot a beam up from each rare item. Two within five blocks share one beam placed between them, so a pile doesn't become a wall of beams.
- `beacon-color` — *default `rgba(255, 215, 0, 180)`, hidden until enabled*  
  Colour of those beams.
- `item-color` — *default `rgba(0, 255, 170, 255)`, hidden until enabled*  
  Colour used for items on the ground.
- `frame-color` — *default `rgba(200, 90, 255, 255)`, hidden until enabled*  
  Colour used for items in frames.
- `shape-mode` — *default `ShapeMode.Both`*  
  Outline only, filled sides only, or both.
- `tracers` — *default `false`*  
  Draw a line from you to each find.


### region-map++

Shows the server's region grid - every region numbered and shaded by which datacentre it runs on, with a marker for the one you're in.

**General**

- `x` — *default `12`*  
  Distance from the left of the screen.
- `y` — *default `148`*  
  Distance from the top of the screen.
- `cell-size` — *default `10`*  
  How big each region square is, in pixels.
- `cell-gap` — *default `1`*  
  Gap between squares, in pixels.

**Show**

- `region-numbers` — *default `true`*  
  Print each region's number inside its square.
- `legend` — *default `true`*  
  Show the colour key listing each datacentre.
- `player-marker` — *default `true`*  
  Mark where you are on the grid.
- `current-region` — *default `true`*  
  Write the region you're standing in, and its datacentre, under the map.
- `highlight-current` — *default `true`*  
  Outline the square you're currently in.

**Colors**

- `transparency` — *default `210`*  
  How solid the region squares are.
- `background` — *default `rgba(0, 0, 0, 150)`*  
  Colour behind the map.
- `player-color` — *default `rgba(255, 255, 255, 255)`, hidden until enabled*  
  Colour of your marker.
- `text-color` — *default `rgba(255, 255, 255, 255)`*  
  Colour of the numbers and labels.


### rtp-finder++

Teleports around with /rtp hunting for rare loot, marks anything it finds with a beacon, and stops itself once it does.

**Command**

- `rtp-command` — *default `"rtp"`*  
  The command to send, without the slash. Usually just rtp.
- `extra-variants` — *default `empty`*  
  Optional extra versions to mix in at random, e.g. "rtp east" and "rtp west". Leave empty to always send the plain command above.
- `min-wait-seconds` — *default `20`*  
  Shortest gap between attempts. The real gap is picked at random between this and the maximum, so the timing never looks mechanical.
- `max-wait-seconds` — *default `45`*  
  Longest gap between attempts.
- `load-timeout-seconds` — *default `20`*  
  Give up waiting for chunks to finish loading after this long and search anyway.

**What To Look For**

- `rare-items` — *default `elytra, skeleton_skull, zombie_head, creeper_head, player_head, piglin_head, netherite_ingot, netherite_block, netherite_scrap, netherite_helmet, netherite_chestplate, netherite_leggings, netherite_boots, netherite_sword, netherite_pickaxe, netherite_axe, netherite_shovel, netherite_hoe, ancient_debris, dragon_egg, dragon_head, beacon, nether_star, enchanted_golden_apple, trident, heart_of_the_sea, wither_skeleton_skull, shulker_box, totem_of_undying, music_disc_pigstep, sponge, wet_sponge`*  
  The loot worth stopping for. Anything here counts as a find whether it's lying on the ground, hanging in an item frame, or sitting in a nearby container.
- `check-dropped` — *default `true`*  
  Count rare items lying on the ground.
- `check-placed` — *default `true`*  
  Count rare blocks that have been placed in the world — a built beacon, a sponge wall, heads on display. These never drop as items, so without this a base full of them looks empty.
- `check-item-frames` — *default `true`*  
  Look inside item frames too — people display their best gear.
- `storage-cluster` — *default `false`*  
  Stop when a lot of containers sit close together. This counts containers rather than reading what's inside them, because a server won't tell you a chest's contents until you open it — a dense pile is a stash regardless.
- `min-storage` — *default `12`, hidden until enabled*  
  How many containers must be nearby to count as a stash.
- `frames-and-stands` — *default `false`*  
  Also stop on clusters of the little things players leave behind — item frames, armour stands and similar.
- `min-frames-stands` — *default `6`, hidden until enabled*  
  How many of those must be nearby to count.
- `search-radius` — *default `96`*  
  How far around you to search after each teleport, in blocks.

**After A Find**

- `set-home` — *default `false`*  
  Save a home at the spot so you can come back. Off by default because it overwrites whichever home slot you pick.
- `home-number` — *default `1`, hidden until enabled*  
  Which home slot to overwrite. It runs delhome on this slot first, then sethome.
- `log-out` — *default `false`*  
  Disconnect afterwards. With set-home on it waits out one more random gap after saving; with set-home off it just waits that gap and then leaves.

**Pacing**

- `wait-longer-on-lag` — *default `true`*  
  When the region you land in is lagging, add extra time before the next teleport rather than hammering a struggling server.
- `extra-wait-seconds` — *default `15`, hidden until enabled*  
  How much time to add when that happens.
- `low-tps-below` — *default `15.0`, hidden until enabled*  
  What counts as lagging.

**Alerts**

- `popup` — *default `true`*  
  Throw a title across the screen on a find.
- `sound` — *default `true`*  
  Play a loud alert on a find, so you hear it from across the room.
- `volume` — *default `5.0`, hidden until enabled*  
  How loud that alert is.
- `chat` — *default `true`*  
  Log what happened in chat: each teleport, each wait, and the find itself.
- `beacon` — *default `true`*  
  Shoot a beam up from the find so you can walk back to it.
- `beacon-color` — *default `rgba(255, 215, 0, 200)`, hidden until enabled*  
  Colour of that beam.


### search-map++

Remembers which ground you have already swept and points you at the ground you have not, so you stop covering the same area twice.

**General**

- `pause-when-still` — *default `false`*  
  Stop recording while you are standing still, so sitting in one spot does not keep marking the same ground as freshly searched.
- `forget-after` — *default `0`*  
  Treat ground as unsearched again after this many minutes. Bases get built, so old sweeps go stale — 0 means never forget.

**Where To Go**

- `suggest-direction` — *default `true`*  
  Work out which compass direction has the most unsearched ground within range and say so. This is the part that stops you covering the same ground twice.
- `look-ahead` — *default `24`, hidden until enabled*  
  How far out to weigh each direction, in chunks. Larger looks at the bigger picture; smaller reacts to the gap right in front of you.
- `draw-arrow` — *default `true`, hidden until enabled*  
  Draw a marker on the ground pointing the way it suggests.

**Overlay**

- `overlay` — *default `true`*  
  Draw the searched area as a small map on screen.
- `map-radius` — *default `24`, hidden until enabled*  
  How many chunks either side of you the map covers.
- `cell-size` — *default `3`, hidden until enabled*  
  How many pixels wide each chunk is on the map.
- `x` — *default `6`, hidden until enabled*  
  Distance from the left of the screen.
- `y` — *default `420`, hidden until enabled*  
  Distance from the top of the screen.
- `stats` — *default `true`, hidden until enabled*  
  Write how much ground you have covered under the map.
- `covered-color` — *default `rgba(60, 200, 120, 150)`, hidden until enabled*  
  Colour for ground you have already been over.
- `gap-color` — *default `rgba(40, 40, 40, 120)`, hidden until enabled*  
  Colour for ground you have not.
- `player-color` — *default `rgba(255, 255, 255, 255)`, hidden until enabled*  
  Colour of your marker on the map.

**In World**

- `frontier` — *default `false`*  
  Outline the edge where searched ground meets unsearched ground, so you can fly along it and sweep cleanly instead of zig-zagging.
- `frontier-y` — *default `120`, hidden until enabled*  
  Height to draw that edge at.
- `frontier-color` — *default `rgba(255, 200, 40, 140)`, hidden until enabled*  
  Colour of the edge.


### signal-scanner++

Hunts for the redstone and wiring signatures that give away hidden bases and farms.

**General**

- `threshold` — *default `8`*  
  Redstone components per chunk to flag.
- `hopper-esp` — *default `false`*  
  Also box individual hoppers, droppers and dispensers.
- `light-anomalies` — *default `true`*  
  Also add score for light-emitting blocks below Y0 (hidden underground lighting = base).

**Render**

- `box-y` — *default `70`*  
  The Y height to draw the box/marker at.
- `render-distance` — *default `512`*  
  How far away (in blocks) things are still drawn.
- `line-color` — *default `rgba(255, 0, 0, 230)`*  
  Colour of the box outline.

**Connected Scan**

- `connected-scan` — *default `false`*  
  Live-scan the blocks below a Y line for clusters of connected redstone/rails/hoppers (contraptions you haven\'t rendered the chunk-data for yet).
- `conn-scan-radius` — *default `6`, hidden until enabled*  
  Chunk radius for the live connected-scan.
- `conn-max-y` — *default `0`, hidden until enabled*  
  Only scan blocks at or below this Y.
- `conn-min-connected` — *default `2`, hidden until enabled*  
  Connected blocks a chunk needs to flag.
- `conn-rails` — *default `true`, hidden until enabled*  
  Count rails.
- `conn-redstone` — *default `true`, hidden until enabled*  
  Count redstone components (wire/repeaters/pistons…).
- `conn-hoppers` — *default `true`, hidden until enabled*  
  Count hoppers.
- `connected-scan-color` — *default `rgba(0, 200, 255, 200)`, hidden until enabled*  
  Colour for connected-scan chunks.


### sound-detector++

Marks where sounds come from — chests, furnaces, pistons, villagers, players, totems, mining and whatever else you pick — with a box and a full-height column, so bases and hidden players give themselves away.

**General**

- `chunk-range` — *default `4`*  
  How many chunks out from yours, in every direction, a sound is marked — at any height, from the bottom of the world to the top. The server only sends sounds within its own hearing distance of you, so going past that finds nothing more.
- `keep-for` — *default `120`*  
  How long a mark stays after the last sound from that spot, in seconds. It fades out over that time. 0 keeps marks until you switch the module off.
- `ignore-near-me` — *default `4`*  
  Leave out sounds within this many blocks of you — your own doors, chests, eating and footsteps-adjacent noise. Sounds your own character makes are always left out.
- `any-block-breaking` — *default `true`*  
  Mark every block somebody else breaks in range, whatever it is. Mining is the loudest thing a hidden player does, and the server tells you about each block that goes.
- `all-sounds` — *default `false`*  
  Mark every sound in range, not just the ones picked below. Noisy — mobs, water and lava all count — but nothing slips past.
- `chat` — *default `true`*  
  Note new sounds in chat with what made them and where. A spot that keeps making noise is noted once, and the same kind of sound in the same chunk at most once every half minute — someone mining is one line, not one per block.

**What to listen for**

- `blocks` — *default `Blocks.CHEST, Blocks.TRAPPED_CHEST, Blocks.ENDER_CHEST, Blocks.BARREL, Blocks.SHULKER_BOX, Blocks.FURNACE, Blocks.BLAST_FURNACE, Blocks.SMOKER, Blocks.BREWING_STAND, Blocks.ANVIL, Blocks.PISTON, Blocks.STICKY_PISTON, Blocks.DISPENSER, Blocks.NOTE_BLOCK, Blocks.NETHER_PORTAL, Blocks.BEACON, Blocks.CONDUIT, Blocks.RESPAWN_ANCHOR, Blocks.BELL, Blocks.COMPOSTER, Blocks.GRINDSTONE, Blocks.SMITHING_TABLE, Blocks.ENCHANTING_TABLE, Blocks.OAK_DOOR, Blocks.IRON_DOOR, Blocks.OAK_TRAPDOOR, Blocks.OAK_FENCE_GATE, Blocks.LEVER, Blocks.CRAFTER, Blocks.JUKEBOX, Blocks.CAMPFIRE`*  
  Blocks whose sounds are marked: opening, firing, brewing, working, ringing and so on. A wooden door covers every wooden door, a shulker box every colour, a piston both kinds. Somebody breaking one of these is marked as well.
- `items` — *default `Items.TOTEM_OF_UNDYING, Items.BONE_MEAL, Items.FLINT_AND_STEEL, Items.FIRE_CHARGE, Items.TRIDENT, Items.CROSSBOW, Items.SHIELD, Items.CHORUS_FRUIT, Items.BUCKET, Items.IRON_HOE, Items.IRON_AXE, Items.NETHERITE_CHESTPLATE, Items.GOAT_HORN, Items.MACE, Items.EGG, Items.ARMADILLO_SCUTE`*  
  Items whose sounds are marked where they were used: a totem popping, bone meal, flint and steel, a bucket, a crossbow, a shield blocking. Any one hoe, axe or shovel covers them all, and any armour piece covers putting armour on. An egg also covers chickens laying, an armadillo scute covers one being shed or brushed off, and a goat horn covers one snapping off.

**Render**

- `shape-mode` — *default `ShapeMode.Both`*  
  How each mark is drawn.
- `column` — *default `true`*  
  Run a thin column through each mark from the bottom of the world to the top, so a sound deep underground or high above is still easy to find.
- `tracers` — *default `false`*  
  Draw a line from your view to each mark.
- `block-color` — *default `rgba(255, 150, 30, 160)`*  
  Colour for sounds made by blocks, and blocks being broken.
- `entity-color` — *default `rgba(255, 50, 60, 160)`*  
  Colour for sounds made by entities.
- `item-color` — *default `rgba(40, 200, 255, 160)`*  
  Colour for sounds made by items being used.
- `other-color` — *default `rgba(200, 200, 200, 120)`*  
  Colour for everything else, with all-sounds on.


### spawn-cluster-finder++

Boxes chunks with unusually dense live hostile-mob counts.

**General**

- `min-spawns` — *default `3`*  
  Minimum hostile mobs in a chunk at once to flag it.
- `rescan-ticks` — *default `40`*  
  Ticks between full rescans.
- `color` — *default `rgba(255, 0, 0, 90)`*  
  Highlight colour.


### spawner-finder++

Highlights mob and trial spawners through terrain, at any height.

**General**

- `mob-spawners` — *default `true`*  
  Classic mob spawners (dungeons, XP farms).
- `trial-spawners` — *default `true`*  
  1.21 trial spawners (trial chambers).
- `below-y-only` — *default `false`*  
  Only report spawners under the height below. Handy when you're hunting stashes and don't care about surface dungeons.
- `below-y` — *default `0`, hidden until enabled*  
  The height that cut-off uses.
- `chat` — *default `true`*  
  Print each new spawner to chat.

**Render**

- `sound` — *default `false`*  
  Play a ping when a new spawner is found.
- `render-distance` — *default `256`*  
  How far away (in blocks) things are still drawn.
- `beam` — *default `false`*  
  Draw a tall vertical beam above each spawner.
- `nametags` — *default `false`*  
  Distance label over each spawner.
- `chunk-outline` — *default `false`*  
  Outline the chunk each spawner is in.
- `tracers` — *default `true`*  
  Draw a line from you to each highlighted thing.
- `shape-mode` — *default `ShapeMode.Both`*  
  How boxes are drawn: outline only, filled sides only, or both.
- `fill-color` — *default `rgba(255, 130, 0, 45)`*  
  Colour of the filled part of the box.
- `line-color` — *default `rgba(255, 130, 0, 255)`*  
  Colour of the box outline.
- `tracer-color` — *default `rgba(255, 130, 0, 160)`, hidden until enabled*  
  Colour of the tracer lines.


### staff-detector++

Alerts (popup/chat/sound) when likely staff go online or offline. Also tracks DonutSMP staff and media: staff list, staff live and the media base finder.

**General**

- `spectator` — *default `true`*  
  Flag tab-list players in spectator mode (common for staff watching you).
- `creative` — *default `true`*  
  Flag tab-list players in creative mode.
- `staff-usernames` — *default `"0Gsummer", "Bigboss_jeff123", "Bronuts", "Dough4", "DrDonutt", "Fallerfly", "FluffyMaster07", "Frwost", "ItszDaBaby", "Itszdeath", "LzouZMp5", "Munkerlich", "NoahvdAa", "Pastagamer08", "Rokezy", "RyuuI_", "W1zoX_", "_chaon", "archivePedro", "bautiedgar", "showered"`*  
  Exact staff usernames — anyone here is always alerted on when they're online (case-insensitive). Pre-filled with known DonutSMP staff; add or remove freely.
- `detect-roles` — *default `true`*  
  Flag anyone whose tab-list name shows a staff tag like (Admin)/(Mod)/[Staff]/(Dev).
- `detect-prefixes` — *default `true`*  
  Turn prefix/name detection on or off. Uses the blacklist and whitelist below.
- `prefix-blacklist` — *default `"dev", "admin", "mod", "owner", "staff", "helper", "\u2605", "\u2606", "\u272A", "\u2B50"`, hidden until enabled*  
  If a player's name contains any of these words/prefixes, flag them (e.g. dev, admin, mod, staff). Also includes the star symbols servers commonly put on staff ranks.
- `prefix-whitelist` — *default `"+", "media", "yt", "twitch", "\uD83D\uDCF7", "\uD83C\uDFA5", "\u25B6"`, hidden until enabled*  
  If a player's name contains any of these, never flag them by name/prefix (e.g. +, media, yt, or the camera icon servers give content creators). Overrides the blacklist and unusual-name check.
- `flag-odd-names` — *default `false`, hidden until enabled*  
  On top of the blacklist, also flag any name with a space or a character a normal Minecraft name can't have (coloured/bracketed staff names). Still respects the whitelist.

**Alerts**

- `online-alert` — *default `true`*  
  Alert when a flagged player comes online / appears.
- `offline-alert` — *default `true`*  
  Alert when a flagged player goes offline / leaves.
- `popup` — *default `false`*  
  Show a title/subtitle popup on screen. Off by default — chat is less intrusive when several staff log on at once.
- `chat` — *default `true`*  
  Print the alert in chat.
- `sound` — *default `false`*  
  Play a sound on alert.

**Panel**

- `panel` — *default `true`*  
  Show a small on-screen list of the flagged staff who are currently online.
- `panel-x` — *default `4`, hidden until enabled*  
  Panel position from the left of the screen.
- `panel-y` — *default `80`, hidden until enabled*  
  Panel position from the top of the screen.
- `panel-text-color` — *default `rgba(255, 80, 80, 255)`, hidden until enabled*  
  Colour of the names in the panel.

**DonutSMP staff list**

- `donut-staff-list` — *default `false`*  
  Keep a list of the DonutSMP staff online (from the known staff and their ranks), mark the vanished and spectating ones, tell you which are on your shard and sound an alarm when one is watching you. Shown in the panel.
- `server-alert` — *default `true`, hidden until enabled*  
  Alarm when a staff member is proven to be on your shard (region), not just online somewhere on the server.

**Staff live**

- `staff-live` — *default `false`*  
  Tell you when DonutSMP staff go live on YouTube or TikTok: a chat line with a watch link, a chime, and a line in the panel with the stream title while they are live. Checks the channels below over the internet.
- `channels` — *default `"yt:wizoxlol", "yt:pastagamer08", "tt:pastagamer08", "tt:theauzzi", "tt:u_vv7_", "yt:DrDonutt"`, hidden until enabled*  
  Channels to watch, as yt:handle or tt:handle.
- `check-every` — *default `60`, hidden until enabled*  
  How often to check the channels, in seconds.

**Media base finder**

- `media-base-finder` — *default `false`*  
  Tell you which DonutSMP media (the camera-tagged team) are on the goliath you land on after /rtp, which is where their base most likely is: a chat line, a big on-screen notice with a chime right after an /rtp, and a small list on screen.
- `media-report-empty` — *default `true`, hidden until enabled*  
  Also say so when there are no media on the goliath.
- `media-status-box` — *default `true`, hidden until enabled*  
  Keep a small list of the media on your goliath on screen.
- `media-scale` — *default `1`, hidden until enabled*  
  Size of the on-screen list.
- `media-box-x` — *default `4`, hidden until enabled*  
  On-screen list position from the left of the screen.
- `media-box-y` — *default `240`, hidden until enabled*  
  On-screen list position from the top of the screen.


### stronghold-finder++

Works out where the stronghold is from two ender eye throws and marks the spot.

**General**

- `auto-detect-throws` — *default `true`*  
  Pick up eye throws automatically as you make them. Turn off to only record throws with the bind.
- `min-separation` — *default `200`*  
  How far apart two throws must be (in blocks) before a guess is trusted. Throws made too close together give wildly inaccurate results.
- `chat` — *default `true`*  
  Print the estimated coordinates in chat.

**Render**

- `render` — *default `true`*  
  Draw a marker at the estimated stronghold.
- `marker-y` — *default `64`, hidden until enabled*  
  Height to draw the marker at.
- `color` — *default `rgba(0, 255, 200, 220)`, hidden until enabled*  
  Colour of the marker.
- `tracer` — *default `true`, hidden until enabled*  
  Draw a line from you to the estimate.


### tunnel-finder++

Finds long straight tunnels players have dug, including ones far underground you'd never stumble across.

**General**

- `1x1` — *default `true`*  
  Crawl tunnels, one block wide and one high. The cheapest way to cover distance underground, so people digging long-haul routes use them and they are easy to miss.
- `1x2` — *default `true`*  
  The ordinary walking tunnel, one wide and two high. By far the most common thing you will find.
- `2x2` — *default `true`*  
  Two wide and two high — a main corridor rather than a branch, so it usually leads somewhere worth following.
- `3x3` — *default `true`*  
  Three by three. Nobody digs this by hand for fun, so it means a highway, a nether route or something built to move a lot of material.
- `min-length` — *default `8`*  
  Minimum straight air-corridor length to flag as a tunnel.
- `max-y` — *default `40`*  
  Only scan below this Y (surface has too many false positives).

**Render**

- `render-distance` — *default `256`*  
  How far away (in blocks) things are still drawn.
- `line-color` — *default `rgba(0, 200, 255, 220)`*  
  Colour of the box outline.


### voice-chat-sniffer++

Highlights the chunk of a deep voice-chat transmitter (passive, no audio).

**General**

- `channel-namespace` — *default `"voicechat"`*  
  Only react to custom payloads in this namespace.
- `max-y` — *default `0`*  
  Only highlight chunks of voices below this Y.
- `forget-seconds` — *default `15`*  
  Seconds before a silent source is forgotten.
- `fill-color` — *default `rgba(0, 200, 255, 45)`*  
  Colour of the filled part of the box.
- `line-color` — *default `rgba(0, 200, 255, 220)`*  
  Colour of the box outline.


## Combat

Fighting tools. Anything that fabricates movement or timing is marked (risky) and off by default, because those are what an anti-cheat objects to.

### attribute-swap++

Swaps slots on attack to refresh weapon attributes/cooldown, and swaps to a Lunge spear to lunge or poke past sword reach. Also swaps to an axe for hits into shields and to a mace for smash hits.

**Modes** — Passive, Auto

**Modes** — Damage, Wind_Burst

**Modes** — Direct, Delayed

**General**

- `swap-on-attack` — *default `true`*  
  Bounce through another hotbar slot each time you attack.
- `swap-slot` — *default `9`, hidden until enabled*  
  Hotbar slot to bounce through (1-9).

**Spear swap**

- `spear-swap` — *default `false`*  
  Swap to your Lunge spear and lunge on a key, and optionally poke enemies past sword reach.
- `lunge-key` — *default `Keybind.none()`, hidden until enabled*  
  Key that swaps to your best Lunge spear and lunges.
- `reach-poke` — *default `false`, hidden until enabled*  
  When you click at an enemy past sword reach but within 4.4 blocks, stab them with a spear instead.
- `switch-back` — *default `true`, hidden until enabled*  
  Go back to the slot you were holding after the stab.

**Shield breaker**

- `shield-breaker` — *default `false`*  
  Swap to your best axe for any hit into a raised shield, so the hit disables it. The PvP bots also swing through shields while this is on, since the axe swap happens for them too.
- `sb-mode` — *default `SbMode.Passive`, hidden until enabled*  
  Passive only swaps when you or a bot attack a shield; Auto also makes the hit itself when the player under your crosshair is about to block.
- `sb-switch-back` — *default `true`, hidden until enabled*  
  Go back to the slot you were holding after the hit.

**Mace**

- `mace` — *default `false`*  
  Swap to your strongest mace when a hit would be a smash (falling), or to a Breach mace when it out-damages your weapon, with an optional smash assist that hits for you at the right moment.
- `mace-auto-swap` — *default `true`, hidden until enabled*  
  Swap to a mace for the hit when it would smash.
- `mace-pick` — *default `McPick.Damage`, hidden until enabled*  
  Damage picks the mace that hits hardest; Wind Burst prefers one with Wind Burst so you bounce back up for another smash.
- `mace-breach-swap` — *default `false`, hidden until enabled*  
  Also swap to a Breach mace on normal hits when it would do at least 15% more damage through armour.
- `mace-swap-back` — *default `true`, hidden until enabled*  
  Go back to the slot you were holding after the hit.
- `mace-smash-assist` — *default `false`, hidden until enabled*  
  Hit the player under your crosshair for you while you are falling fast enough to smash.
- `mace-smash-timing` — *default `McSmashTiming.Delayed`, hidden until enabled*  
  Direct hits as soon as the smash is ready; Delayed waits a tick when that still lands, for a fuller swing.
- `mace-min-fall` — *default `3`, hidden until enabled*  
  How far you have to have fallen, in blocks, before smash assist hits.
- `mace-mobs` — *default `false`, hidden until enabled*  
  Let smash assist hit mobs too, not just players.


### auto-city++

Breaks the block beside a target in a hole to expose them.

**Modes** — Classic, Precise

**General**

- `target-range` — *default `5`*  
  How far away a target can be (blocks).
- `timing-jitter` — *default `0`*  
  Randomly space out the block-break so it isn't a perfect fixed rhythm (%).
- `break-range` — *default `5`*  
  How far away you can break (blocks).
- `engine` — *default `Engine.Classic`*  
  Classic keeps breaking the side block of any target in a hole while on. Precise picks the best enemy in a hole, mines the surround block a crystal can blow through with the right tool and a human turn, says what happened, then turns itself off so the crystal aura can finish.


### auto-log++

Auto-disconnect at low health or when a player approaches.

**General**

- `health` — *default `6`*  
  Disconnect at/below this health (0 = off).
- `on-player` — *default `false`*  
  Also disconnect when a player comes within range.
- `player-range` — *default `32`, hidden until enabled*  
  How close a player must be to react (blocks).


### bombaura++

Auto anchor/bed aura (place, charge, detonate on nearby enemies).

**Modes** — Anchor, Bed

**Modes** — Classic, Precise

**General**

- `mode` — *default `Mode.Anchor`*  
  Anchor (any dim) or Bed (Nether/End).
- `target-range` — *default `5`*  
  How far away a target can be (blocks).
- `place-range` — *default `5`*  
  How far away you can place (blocks).
- `step-delay` — *default `2`*  
  Ticks between place/charge/detonate.
- `min-damage` — *default `6`*  
  Only detonate if it would deal at least this to the target.
- `max-self-damage` — *default `8`*  
  Never detonate if it would deal more than this to you.
- `engine` — *default `Engine.Classic`*  
  Classic places, charges and detonates anchors and beds. Precise places, charges and detonates anchors where they hurt the target most and you least, turns at a human pace and keeps clear of loot; its settings are in the Precise engine group.

**Bypass**

- `miss-chance` — *default `0`*  
  Chance (%) to skip a step this cycle, like a human hesitating. 0 = never (fastest but most robotic).
- `timing-jitter` — *default `0`*  
  Randomly vary the step delay by +/- this % so it isn't a perfect fixed rhythm.

**Precise engine**

- `precise-min-damage` — *default `6`*  
  Least damage an anchor has to deal to the target to be worth placing.
- `precise-max-self-damage` — *default `6`*  
  Most damage an anchor may deal to you.
- `precise-render` — *default `true`*  
  Show the chosen spot with the damage it deals to the target and to you.
- `precise-render-color` — *default `rgba(255, 154, 60, 255)`, hidden until enabled*  
  Colour of the chosen-spot box.
- `precise-turn-speed` — *default `4.5`*  
  How fast the engine turns toward a spot (higher is faster).
- `precise-protect-loot` — *default `true`*  
  Never blow up an anchor next to dropped items worth keeping.


### bow-aimbot++

Auto-aims your bow at the nearest target while drawing.

**General**

- `range` — *default `40`*  
  How far out (in blocks) this reaches.
- `aim-noise` — *default `0.0`*  
  Add a tiny random wobble (degrees) to the auto-aim so it doesn't lock on with robotic precision.


### combat-extras++

Small combat helpers: bow-spam, auto-exp, fast XP, d-tap, W-tap, friend guard, hover totem, jump reset, knockback delay and a triggerbot and aim assist.

**Modes** — W_Tap, S_Tap

**Modes** — Off, Smart, Only

**General**

- `bow-spam` — *default `false`*  
  Rapidly fire the bow.
- `auto-exp` — *default `false`*  
  Automatically throw XP bottles.
- `d-tap` — *default `false`*  
  Double-tap to trigger.

**Friend guard**

- `friend-guard` — *default `false`*  
  Stops you from hitting players on your friends list, including spear stabs.
- `friend-guard-hint` — *default `true`, hidden until enabled*  
  Say on the action bar when a hit on a friend was held back.

**Hover totem**

- `hover-totem` — *default `false`*  
  With any container open, swaps the totem under your cursor into your offhand.
- `hotbar-refill` — *default `false`, hidden until enabled*  
  Once the offhand already holds a totem, put hovered totems into a hotbar slot instead.
- `hotbar-slot` — *default `1`, hidden until enabled*  
  Hotbar slot (1-9) that hotbar refill fills.

**Jump reset**

- `jump-reset` — *default `false`*  
  Jumps on the tick knockback lands to take less of it. Only while you sprint forward on the ground.

**Knockback delay**

- `knockback-delay (risky)` — *default `false`*  
  Takes some hits' knockback a random moment late: a little in the air, longer on the ground. Delayed knockback is something anti-cheats look for.
- `kb-chance` — *default `40`, hidden until enabled*  
  Chance a hit's knockback is delayed (%).
- `kb-air-min` — *default `50`, hidden until enabled*  
  Shortest delay while in the air (ms).
- `kb-air-max` — *default `100`, hidden until enabled*  
  Longest delay while in the air (ms).
- `kb-ground-min` — *default `200`, hidden until enabled*  
  Shortest delay while on the ground (ms).
- `kb-ground-max` — *default `250`, hidden until enabled*  
  Longest delay while on the ground (ms).
- `kb-not-in-water` — *default `false`, hidden until enabled*  
  Never delay knockback while you are in water.
- `kb-only-near-enemies` — *default `true`, hidden until enabled*  
  Only delay knockback with an enemy player within 6 blocks.

**Fast XP**

- `fast-xp` — *default `false`*  
  Throw experience bottles faster while you hold use with them in hand, by cutting the right-click delay. Unlike auto-exp it only throws while you hold the key.
- `fast-xp-delay` — *default `0`, hidden until enabled*  
  Ticks between throws. 0 throws every tick.

**W tap**

- `w-tap` — *default `false`*  
  Right after a sprint hit, let go of forward for a moment so your sprint resets and the next hit knocks back too.
- `w-tap-mode` — *default `WTapMode.W_Tap`, hidden until enabled*  
  W Tap lets go of forward; S Tap also presses back for the moment.
- `w-tap-hold` — *default `1`, hidden until enabled*  
  Ticks to keep forward released.

**Triggerbot**

- `triggerbot` — *default `false`*  
  Hit the enemy under your crosshair once your swing is fully charged, after a short reaction delay, timing crits when it can. You still aim; it only clicks.
- `tb-reaction` — *default `3`, hidden until enabled*  
  Ticks to wait after a new target comes under the crosshair before the first hit (a little random spread is added).
- `tb-crits` — *default `TbCrits.Smart`, hidden until enabled*  
  Off hits as soon as charged; Smart waits briefly for a crit when you are in the air or jumping; Only hits on crits alone.
- `tb-hold-attack` — *default `false`, hidden until enabled*  
  Only hit while you are holding the attack button.
- `tb-players` — *default `true`, hidden until enabled*  
  Hit players.
- `tb-hostiles` — *default `false`, hidden until enabled*  
  Hit hostile mobs.
- `tb-invisible` — *default `false`, hidden until enabled*  
  Hit invisible targets too.
- `tb-weapons-only` — *default `true`, hidden until enabled*  
  Only hit while holding a sword, axe, mace or other melee weapon.

**Aim assist**

- `aim-assist` — *default `false`*  
  While you move the mouse, eases your crosshair onto the nearest enemy player in range at a slightly random pace. It only adds to your own mouse movement, never turns you against it, and stops while you mine or use an item.
- `aim-range` — *default `4.0`, hidden until enabled*  
  How far away a player can be, in blocks.
- `aim-fov` — *default `60`, hidden until enabled*  
  How wide a cone in front of you to pick players from, in degrees.
- `aim-speed` — *default `60`, hidden until enabled*  
  Most it turns your view, in degrees per second.
- `aim-weapons-only` — *default `true`, hidden until enabled*  
  Only help while holding a sword, axe, mace or other melee weapon.
- `aim-vertical` — *default `true`, hidden until enabled*  
  Also ease your view up and down, not only side to side.


### combat-macros++

Anchor / wind-pearl combo macros on a keybind, plus right-click anchor and crystal macros and a key to throw pearls or wind charges.

**Modes** — Anchor, WindPearl

**Modes** — Single, Double

**Modes** — Detonate, Cancel

**General**

- `macro` — *default `Which.Anchor`*  
  The command/text the macro runs.

**Anchor macro**

- `anchor-macro` — *default `false`*  
  Hold right-click with a respawn anchor to place, charge and blow it up, with an optional glowstone guard block. While this is on, combat-macros++ stays on and runs it instead of the one-shot macro above.
- `anchor-mode` — *default `AmMode.Single`, hidden until enabled*  
  Single charges and blows one anchor; Double places a second anchor for a bigger blast.
- `anchor-delay` — *default `0`, hidden until enabled*  
  Ticks to wait between steps.
- `safe-anchor` — *default `true`, hidden until enabled*  
  Put a glowstone between you and the anchor before it goes off, to block the blast.
- `if-unguarded` — *default `AmWithoutGuard.Detonate`, hidden until enabled*  
  What to do when the glowstone guard cannot be placed: blow it anyway, or cancel.
- `anchor-switch-back` — *default `false`, hidden until enabled*  
  Go back to the slot you were holding afterwards.
- `protect-loot` — *default `true`, hidden until enabled*  
  Do not blow anchors while a killed player's loot is lying nearby.

**Crystal macro**

- `crystal-macro` — *default `false`*  
  Hold right-click with crystals to break and place them at your crosshair, placing obsidian first when needed. While this is on, combat-macros++ stays on and runs it instead of the one-shot macro above.
- `break-delay` — *default `0`, hidden until enabled*  
  Ticks between breaking crystals.
- `place-delay` — *default `0`, hidden until enabled*  
  Ticks between placing crystals.
- `auto-obsidian` — *default `true`, hidden until enabled*  
  Place obsidian first when you aim at a spot a crystal cannot go.
- `obsidian-delay` — *default `2`, hidden until enabled*  
  Ticks to wait after placing obsidian.
- `crystal-switch-back` — *default `true`, hidden until enabled*  
  Go back to the slot you were holding when you let go.
- `max-self-damage` — *default `8`, hidden until enabled*  
  Never place a crystal that would hurt you more than this.
- `human-pace` — *default `true`, hidden until enabled*  
  Keep the click pace near a fast human's.

**Key throw**

- `key-throw` — *default `false`*  
  Throw an ender pearl or a wind charge with a key and swap back to your item. While this is on, combat-macros++ stays on and runs it instead of the one-shot macro above.
- `pearl-key` — *default `Keybind.none()`, hidden until enabled*  
  Key that throws an ender pearl.
- `wind-charge-key` — *default `Keybind.none()`, hidden until enabled*  
  Key that throws a wind charge.


### crystal-aura++

Places and blows end crystals for you. Also carries the helpers: crystals you hit vanish on your client straight away so you can chain into the next one, and the best spot to place is highlighted. Turn place and break off to use it as helpers only.

**Modes** — Classic, Precise

**General**

- `target-range` — *default `8`*  
  How far away a target can be (blocks).
- `place-range` — *default `5`*  
  How far away you can place (blocks).
- `break-range` — *default `5`*  
  How far away you can break (blocks).
- `max-speed` — *default `true`*  
  Place and break as fast as the delays allow.
- `multi-crystal` — *default `false`*  
  Place on several bases around the target each tick.
- `multi-max` — *default `3`, hidden until enabled*  
  Most crystals to place at once.
- `walk-through` — *default `true`*  
  Place/break without line of sight.
- `place` — *default `true`*  
  Place crystals automatically.
- `break` — *default `true`*  
  Break crystals automatically.
- `place-delay` — *default `0`*  
  Ticks between placements.
- `break-delay` — *default `0`, hidden until enabled*  
  Ticks between breaks.
- `max-self-damage` — *default `8`*  
  Don't act if it would deal more than this much damage to you.
- `engine` — *default `Engine.Classic`*  
  Classic uses the settings in this group, Helpers and Bypass. Precise picks the spot worth the most damage to the target for the least to you, works anchors in with bombaura++ on its Precise engine, turns at a human pace and keeps loot safe; its settings are in the Precise engine group.

**Helpers**

- `desync-fix` — *default `true`*  
  Remove crystals you attack on your client straight away, so you can hit the next one without waiting for the server. Also available as the standalone crystal-optim++ module; running both is harmless.
- `remove-range` — *default `6`, hidden until enabled*  
  Range to client-side remove crystals within (blocks).
- `show-placement` — *default `false`*  
  Highlight the single best obsidian/bedrock base to place a crystal on against the nearest target.
- `placement-color` — *default `rgba(0, 255, 120, 200)`, hidden until enabled*  
  Colour of the best-placement highlight.

**Bypass**

- `miss-chance` — *default `0`*  
  Chance (%) to skip an attack this tick, like a human misclicking. 0 = never miss (fastest but most robotic).
- `timing-jitter` — *default `0`*  
  Randomly vary the delays by +/- this % so they aren't a perfect fixed rhythm.

**Precise engine**

- `precise-require-hold` — *default `false`*  
  Only run while the hold key is held down.
- `precise-hold-key` — *default `Keybind.fromButton(3)`, hidden until enabled*  
  Key (or mouse button) that has to be held for the aura to run when require hold is on.
- `precise-place-delay` — *default `0`*  
  Ticks to wait between placing crystals.
- `precise-break-delay` — *default `0`*  
  Ticks to wait between breaking crystals.
- `precise-min-damage` — *default `4`*  
  Least damage a crystal has to deal to the target to be worth placing or breaking.
- `precise-max-self-damage` — *default `8`*  
  Most damage a crystal may deal to you.
- `precise-face-place` — *default `true`*  
  Allow crystals at the target's face height when they are in a hole and low on health.
- `precise-force-face-place` — *default `Keybind.none()`*  
  Hold this key to face-place regardless of the target's health.
- `precise-auto-obsidian` — *default `true`*  
  Place obsidian to crystal on when there is no good spot.
- `precise-switch-back` — *default `true`*  
  Go back to the slot you were holding once the aura is idle.
- `precise-turn-speed` — *default `4.5`*  
  How fast the aura turns toward a spot (higher is faster).
- `precise-view-angle` — *default `90`*  
  Only use spots within this many degrees of where you are looking.
- `precise-humanize` — *default `true`*  
  Turn and click at a human pace instead of snapping instantly.
- `precise-protect-loot` — *default `true`*  
  Never blow up a crystal next to dropped items worth keeping.
- `precise-render` — *default `true`*  
  Show the chosen spot with the damage it deals to the target and to you.
- `precise-render-color` — *default `rgba(214, 92, 255, 255)`, hidden until enabled*  
  Colour of the chosen-spot box.


### crystal-optim++

Makes crystals you hit vanish on your client straight away so you can chain into the next one, and highlights the best spot to place.

**General**

- `desync-fix` — *default `true`*  
  Client-side remove crystals you attack (faster crystals).
- `remove-range` — *default `6`, hidden until enabled*  
  How close a crystal must be for the desync fix to remove it on your client (blocks).
- `show-placement` — *default `false`*  
  Highlight the optimal crystal base around the nearest target.
- `target-range` — *default `8`, hidden until enabled*  
  How far away a player can be and still be targeted (blocks).
- `max-self-damage` — *default `8`, hidden until enabled*  
  Never suggest a placement that would deal more than this much damage to you.
- `color` — *default `rgba(0, 255, 0, 90)`, hidden until enabled*  
  Colour of the best-placement highlight.

**Smart removal**

- `smart-removal` — *default `false`*  
  Instead of the desync fix above, remove only the crystal your hit really breaks on the server (it checks your weapon, cooldown and the crystal's state), and put it back if the server keeps it.


### fast-bow++

Draw bows and crossbows much faster than normal.

**Modes** — Full, Instant, Rapid, Desync

**General**

- `mode` — *default `Mode.Full`*  
  Release strategy. Full = server-safe full power; Instant = fastest release where the server allows it; Rapid = max fire rate; Desync = experimental server trick.
- `bows` — *default `true`*  
  Affect bows (including modded).
- `crossbows` — *default `true`*  
  Affect crossbows.
- `charge-time` — *default `0`, hidden until enabled*  
  Instant mode on a REMOTE server: ticks to draw before releasing (0 = weakest/instant, 20 = full vanilla). Ignored where you control the server.
- `hold-to-repeat` — *default `false`*  
  Auto re-draw and fire again while you hold the use key.
- `spam-delay` — *default `1`*  
  Ticks between shots for Rapid/Desync/spam.


### godmode++

Makes you effectively unkillable — negates fall damage, knockback and other harm, with a DonutSMP-specific no fall. How much applies depends on the server.

**General**

- `full-invincible` — *default `true`*  
  Keeps your health topped up so you stay alive. How much applies depends on the server.
- `no-fall-damage` — *default `true`*  
  Spoof on-ground packets while falling so the server never applies fall damage. Works on most servers and singleplayer.
- `anti-knockback` — *default `true`*  
  Cancel the velocity packets the server sends to knock you back. You won't get shoved by hits or explosions.
- `instant-kill` — *default `false`*  
  While held, instantly kills the entity you're looking at. Whether it works depends on the server. Off by default so you don't wipe everything the moment godmode turns on.
- `infinite-hunger` — *default `true`*  
  Keep food and saturation topped up so the hunger bar never drops and sprint never cuts out. In singleplayer this also stops starvation entirely; on servers the bar may still flicker since the server tracks real hunger, but it keeps it pinned full client-side.
- `regen` — *default `true`*  
  Continuously heals you back to full (works alongside or instead of full invincibility). How much applies depends on the server.

**DonutSMP no fall**

- `donut-no-fall` — *default `false`*  
  DonutSMP no fall: after a fall of more than 3 blocks it rewrites your movement packets as not on the ground until you have landed for a few packets, so DonutSMP never counts the fall. Used instead of no-fall-damage above.


### hit-particles++

Spawns particles on the entity you attack.

**Modes** — Crit, Damage, Flame, Heart, Explosion

**Modes** — Crit, Magic_Crit, Spark, Flame, Soul_Flame, End_Rod, Totem, Heart, Dust

**Modes** — Impact, Body

**Modes** — Living, Players, All

**Modes** — Custom, Accent

**Modes** — Mixed, Ankh, Scarab, Sand, Spark

**Modes** — Spark, Sand, Ankh, Scarab, Mixed

**Modes** — Sand, Spark, Ankh, Scarab, Mixed

**Modes** — Theme, Manual

**General**

- `particle` — *default `Particle.Crit`*  
  Which particle to use.
- `count` — *default `12`*  
  How many particles to spawn.

**Impact bursts**

- `impact-bursts` — *default `false`*  
  Use impact bursts instead of the classic burst above: fired on the hit itself and aimed out from where it landed, with more particle types, crits only and a target filter.
- `type` — *default `IbType.Crit`, hidden until enabled*  
  Which particle the burst uses.
- `amount` — *default `10`, hidden until enabled*  
  How many particles each hit spawns.
- `spread` — *default `1`, hidden until enabled*  
  How far and fast the burst spreads.
- `origin` — *default `IbOrigin.Impact`, hidden until enabled*  
  Impact starts the burst where the hit landed; Body spreads it over the whole target.
- `only-crits` — *default `false`, hidden until enabled*  
  Only burst on critical hits.
- `targets` — *default `IbTargets.Living`, hidden until enabled*  
  Which hits get a burst: living things, only players, or anything you hit.
- `dust-color-mode` — *default `IbDustColorMode.Accent`, hidden until enabled*  
  Accent follows the Meteor GUI accent colour; Custom uses the colour below.
- `dust-color` — *default `rgba(245, 245, 247, 255)`, hidden until enabled*  
  Dust colour when the colour mode is Custom.
- `dust-size` — *default `1`, hidden until enabled*  
  Size of the dust specks.

**Glyph particles**

- `glyph-particles` — *default `false`*  
  Draw ankh, scarab, sand and spark glyphs in the world when a totem pops, behind flying pearls, arrows and tridents, and under your feet as you walk.
- `pops` — *default `true`, hidden until enabled*  
  Burst glyphs out of anyone who pops a totem.
- `pop-glyph` — *default `GpPopGlyph.Mixed`, hidden until enabled*  
  Which glyph totem pops use. Mixed cycles through all of them.
- `pop-burst` — *default `26`, hidden until enabled*  
  How many glyphs a totem pop throws out.
- `own-pops` — *default `true`, hidden until enabled*  
  Burst glyphs when your own totem pops too.
- `projectiles` — *default `true`, hidden until enabled*  
  Leave a glyph trail behind flying projectiles.
- `pearls` — *default `true`, hidden until enabled*  
  Trail ender pearls.
- `arrows` — *default `true`, hidden until enabled*  
  Trail arrows.
- `tridents` — *default `true`, hidden until enabled*  
  Trail tridents.
- `trail-glyph` — *default `GpTrailGlyph.Spark`, hidden until enabled*  
  Which glyph the projectile trails use.
- `trail-density` — *default `2`, hidden until enabled*  
  Glyphs per projectile each tick.
- `footsteps` — *default `false`, hidden until enabled*  
  Kick up glyphs under your feet as you walk.
- `step-glyph` — *default `GpStepGlyph.Sand`, hidden until enabled*  
  Which glyph your footsteps use.
- `step-density` — *default `2`, hidden until enabled*  
  Glyphs per step each tick.
- `size` — *default `1`, hidden until enabled*  
  Size of every glyph.
- `lifetime` — *default `1.4`, hidden until enabled*  
  How long a glyph lasts, in seconds.
- `limit` — *default `240`, hidden until enabled*  
  Most glyphs alive at once.
- `halo` — *default `true`, hidden until enabled*  
  Draw a soft glow around each glyph.
- `color-mode` — *default `GpColorMode.Theme`, hidden until enabled*  
  Theme follows the Meteor GUI accent colour; Manual uses the two colours below.
- `main-color` — *default `rgba(64, 134, 246, 255)`, hidden until enabled*  
  Main glyph colour when the colour mode is Manual.
- `second-color` — *default `rgba(27, 60, 158, 255)`, hidden until enabled*  
  Second glyph colour when the colour mode is Manual.


### pvp-bot++

Fights the nearest enemy player on its own: with a sword or axe (keeping out of their reach while charging, timing crits, strafing, eating golden apples), or with crystals and anchors (steering the crystal, anchor and city modules, guarding, eating, mending, refilling and pearling).

**Modes** — Sword, Crystal, Tpahere

**Modes** — Patient, Aggressive

**Modes** — A_to_Z, Z_to_A, Random

**General**

- `mode` — *default `Mode.Sword`*  
  Sword fights up close with a sword or axe. Crystal fights with end crystals and respawn anchors, steering crystal-aura++, bombaura++ and auto-city++ on their precise engines. Tpahere sends /tpahere to online players one at a time and fights whoever arrives (servers can detect this).

**Sword**

- `style` — *default `Style.Patient`*  
  Patient waits for full-charge swings at a safe distance; Aggressive pushes in closer and crits more often.
- `fight-range` — *default `16`, hidden until enabled*  
  How far away (blocks) an enemy player can be to be picked as a target.
- `turn-speed` — *default `1.0`, hidden until enabled*  
  How quickly the bot turns to face its target, relative to a person.
- `strafe` — *default `true`, hidden until enabled*  
  Circle sideways around the target while fighting.
- `jump-crits` — *default `true`, hidden until enabled*  
  Jump so swings land as critical hits when it is safe to.
- `jump-reset` — *default `true`, hidden until enabled*  
  Jump on the tick a hit lands on you, to take less knockback.
- `gapple-below-hp` — *default `10`, hidden until enabled*  
  Eat a golden apple once health drops to this (0 = never).

**Crystal**

- `crystal-range` — *default `16`, hidden until enabled*  
  How far away (blocks) an enemy player can be to be picked as a target.
- `crystal-anchors` — *default `true`, hidden until enabled*  
  Fight with respawn anchors as well as crystals (never in the Nether).
- `crystal-knock-up` — *default `true`, hidden until enabled*  
  Hit the target into the air so crystals catch them off the ground.
- `crystal-break-holes` — *default `true`, hidden until enabled*  
  Mine open the target's hole with auto-city++ when they camp in one.
- `crystal-guard-anchors` — *default `true`, hidden until enabled*  
  Keep the target from using your own anchors against you.
- `crystal-surround` — *default `true`, hidden until enabled*  
  Box your own feet in obsidian when it is safe to.
- `crystal-eat-below` — *default `14`, hidden until enabled*  
  Eat a golden apple once health drops to this.
- `crystal-mend-armor` — *default `true`, hidden until enabled*  
  Throw experience bottles at your feet to mend damaged armour between fights.
- `crystal-escape-pearls` — *default `true`, hidden until enabled*  
  Throw an ender pearl away when about to die with no totem.
- `crystal-chase-pearls` — *default `true`, hidden until enabled*  
  Follow a target who pearls away.
- `crystal-refill` — *default `true`, hidden until enabled*  
  Keep the hotbar stocked with crystals, obsidian, anchors, glowstone and totems from your inventory.
- `crystal-learn` — *default `true`, hidden until enabled*  
  Remember how each rival fights between sessions (saved in the Shama config folder) and adapt to them.
- `crystal-strafe` — *default `true`, hidden until enabled*  
  Circle around the target while fighting.

**Tpahere**

- `tpa-command` — *default `TpCommand.tpahere`, hidden until enabled*  
  Send /tpahere (they come to you) or /tpa (you go to them).
- `tpa-order` — *default `TpOrder.A_to_Z`, hidden until enabled*  
  Which order to go through online players' names.
- `tpa-letters` — *default `""`, hidden until enabled*  
  Only send to names starting with these letters: leave empty for all, or e.g. abc or k-m.
- `tpa-start-letter` — *default `""`, hidden until enabled*  
  Letter to start from in the order.
- `tpa-numbers` — *default `false`, hidden until enabled*  
  Also go through names starting with 0-9 and _.
- `tpa-bedrock` — *default `false`, hidden until enabled*  
  Only send to Bedrock players (names starting with a dot).
- `tpa-repeat` — *default `true`, hidden until enabled*  
  Start over from the first letter after the last one.
- `tpa-delay` — *default `1`, hidden until enabled*  
  Seconds between requests.
- `tpa-skip-offline` — *default `true`, hidden until enabled*  
  Skip players who have left before their turn comes.
- `tpa-joiners-first` — *default `false`, hidden until enabled*  
  Send to players who just joined before continuing the order.
- `tpa-never-request` — *default `empty`, hidden until enabled*  
  Names that never get a request.
- `tpa-send-minutes` — *default `0`, hidden until enabled*  
  Send requests for this many minutes, then rest (0 = never rest).
- `tpa-rest-minutes` — *default `0`, hidden until enabled*  
  Minutes to rest between sending spells.
- `tpa-pause-radius` — *default `6`, hidden until enabled*  
  Stop sending while any player is within this many blocks.
- `tpa-resume-after` — *default `2.5`, hidden until enabled*  
  Seconds to wait after the last player leaves the pause radius before sending again.
- `tpa-attack` — *default `true`, hidden until enabled*  
  Hit players who arrive within the attack radius.
- `tpa-attack-radius` — *default `1.5`, hidden until enabled*  
  How close (blocks) an arriving player has to be before you hit them.
- `tpa-sword-slot` — *default `0`, hidden until enabled*  
  Hotbar slot of your sword (0 = find one).
- `tpa-eat-below` — *default `5`, hidden until enabled*  
  Eat a golden apple below this many hearts (0 = never).
- `tpa-apple-slot` — *default `0`, hidden until enabled*  
  Hotbar slot of your apples (0 = find them).
- `tpa-eat-cooldown` — *default `2.5`, hidden until enabled*  
  Seconds to wait between apples.
- `tpa-enchanted-first` — *default `false`, hidden until enabled*  
  Eat enchanted golden apples before plain ones.
- `tpa-auto-respawn` — *default `true`, hidden until enabled*  
  Respawn straight away after dying.
- `tpa-respawn-command` — *default `""`, hidden until enabled*  
  Command to run after respawning, e.g. /home.
- `tpa-auto-sell` — *default `true`, hidden until enabled*  
  Sell what you pick up with /sell, keeping the never-sell items.
- `tpa-never-sell` — *default `"diamond_sword", "golden_apple", "totem_of_undying"`, hidden until enabled*  
  Items auto sell always keeps.


### self-defense++

Self web / trap / anvil in one module.

**General**

- `web` — *default `false`*  
  Trap attackers in cobwebs.
- `web-double` — *default `false`, hidden until enabled*  
  Also web your upper hitbox.
- `trap` — *default `false`*  
  Obsidian around you.
- `anvil` — *default `false`*  
  Anvil two blocks above you.


### wallbang++

Lets you attack targets through walls. Whether it lands depends on the server.

**Modes** — Nearest, LowestHealth, LowestArmor, ClosestAngle, Random

**Modes** — None, Client, Silent

**General**

- `target-priority` — *default `Target.Nearest`*  
  Which entity to hit when several are in range.
- `rotation` — *default `Rotation.None`*  
  None = don't aim; Client = turn your view; Silent = send look packets only (server sees the aim, your camera doesn't move).
- `range` — *default `4.5`*  
  Max distance to a target (blocks).
- `attack-delay` — *default `10`*  
  Ticks between attacks (lower = faster).
- `miss-chance` — *default `0`*  
  Chance (%) to skip an attack this cycle, like a human misclicking. 0 = never miss.
- `timing-jitter` — *default `0`*  
  Vary the attack delay by +/- this % so it isn't a perfect fixed rhythm.
- `players-only` — *default `true`*  
  Only target players.


## Movement

Getting around. Flight, elytra, freecam and movement helpers.

### auto-wasp++

Auto-fly pursuit that holds an offset over the nearest target.

**General**

- `target-range` — *default `64`*  
  How far away a target can be (blocks).
- `horizontal-speed` — *default `1.5`*  
  Horizontal speed (blocks/tick).
- `vertical-speed` — *default `0.8`*  
  Vertical speed (blocks/tick).
- `offset-y` — *default `3`*  
  Height to hold above the target.
- `avoid-landing` — *default `true`*  
  Don't dive into the ground.


### click-tp++

Blink forward along your look, or teleport onto any block you right-click.

**General**

- `distance` — *default `6`*  
  Maximum distance in blocks.
- `steps` — *default `4`*  
  Packets to split the jump into (more = smoother/safer).

**Right-click teleport**

- `right-click-teleport (risky)` — *default `false`*  
  Keep click-tp++ on and teleport onto any block you right-click with an empty hand or a tool, up to 210 blocks away. Sends a burst of on-ground packets first so the server accepts the long move. Replaces the one-shot blink above.


### elytra-fly++

Enhanced elytra flight with extra control and boost options.

**Modes** — Vanilla, Pitch40, Packet, Bounce

**General**

- `mode` — *default `Mode.Vanilla`*  
  Which mode to use.
- `horizontal-speed` — *default `1.0`, hidden until enabled*  
  Glide speed (Vanilla/Packet).
- `vertical-speed` — *default `0.5`, hidden until enabled*  
  Up/down speed on jump/sneak (Vanilla/Packet).
- `fall-multiplier` — *default `0.01`, hidden until enabled*  
  How fast you sink when not holding jump (Vanilla/Packet).
- `sprint` — *default `true`*  
  Keep sprinting while flying.

**Pitch40**

- `upper-bounds` — *default `120`, hidden until enabled*  
  Climb until you reach this Y, then dive.
- `lower-bounds` — *default `70`, hidden until enabled*  
  Dive until you reach this Y, then climb.
- `rotation-speed-up` — *default `3`, hidden until enabled*  
  How fast it pitches up when climbing.
- `rotation-speed-down` — *default `3`, hidden until enabled*  
  How fast it pitches back down when diving.

**Extras**

- `auto-take-off` — *default `false`*  
  Start gliding automatically when you hold jump in the air with an elytra.
- `auto-hover` — *default `false`*  
  Hold altitude when you're not pressing anything (Vanilla/Packet).
- `no-crash` — *default `false`*  
  Cut horizontal speed before you fly into a wall.
- `crash-look-ahead` — *default `6`, hidden until enabled*  
  Blocks ahead to check for no-crash.
- `auto-firework` — *default `false`*  
  Fire a rocket by itself whenever you drop below the speed below, so a long flight keeps going without you holding it up. Rockets come from your hotbar and it only fires while you are actually gliding.
- `min-speed` — *default `20.0`, hidden until enabled*  
  Speed you have to fall under before another rocket goes off, in blocks a second.
- `min-y` — *default `80`, hidden until enabled*  
  Do not fire below this height — no point burning rockets while you are still climbing out of a hole.
- `firework-delay` — *default `40`, hidden until enabled*  
  Ticks to wait between rockets.
- `boost` — *default `false`*  
  Extra forward burst while holding sprint, no rockets.
- `boost-amount` — *default `1.5`, hidden until enabled*  
  How much extra speed each boost adds.


### fast-climb++

Climb ladders/vines faster.

**General**

- `speed` — *default `0.5`*  
  How fast (higher = faster).


### flight++

Fly freely. How well it holds up depends on the server's anti-cheat.

**Modes** — Creative, Velocity, Motion, Glide, Jetpack, Bounce, Smooth, Static, Packet, Vanilla

**General**

- `mode` — *default `Mode.Creative`*  
  Flight method, each bypassing differently. Creative flips the ability flag; Velocity/Motion/Glide drive velocity; Bounce adds a hover wobble; Smooth eases momentum; Static is a dead-stop hover; Packet reports on-ground; Jetpack thrusts where you look.
- `anti-kick` — *default `false`*  
  Periodically send a fake on-ground packet so servers that kick on prolonged airtime (rather than checking velocity) don't flag you. Independent of mode.
- `anti-kick-interval` — *default `60`, hidden until enabled*  
  Ticks between the fake on-ground reports.
- `speed` — *default `0.5`*  
  Horizontal flight speed (blocks/tick) for the non-creative modes.
- `vertical-speed` — *default `0.5`*  
  Up/down speed for jump/sneak (non-creative modes).
- `creative-fly-speed` — *default `1.0`*  
  Fly speed for Creative mode (1.0 = vanilla default).
- `vanilla-pulldown-interval` — *default `8`, hidden until enabled*  
  Vanilla mode: every N ticks, drop briefly so the server's "time in air" counter resets. This is the NCP-style trick that gets past anticheats that kick for being airborne too long. Lower = safer but jerkier.


### freecam++

Smooth free-flying detached camera with pathing / rotate / sneak options.

**Modes** — Ignore, RealBody

**General**

- `speed` — *default `0.5`*  
  Camera fly speed (blocks per tick).
- `vertical-speed` — *default `1.2`*  
  Multiplies how fast you rise and fall against your normal speed. Under 1 makes it easier to hold a height while you look around; over 1 gets you up and down a shaft quickly.
- `vertical-affects-keys` — *default `true`*  
  Apply the multiplier to jump and sneak, so tapping up or down moves you at the boosted rate.
- `vertical-affects-look` — *default `false`*  
  Apply it to the up-and-down part of flying where you look, too. Leave this off if you want flying forward to feel normal and only the jump and sneak keys to be quicker.
- `scroll-remembers` — *default `true`*  
  Keep whatever you scrolled to for next time instead of snapping back to the slider value when you close the camera. Off means the scroll only lasts for that session.
- `click-action` — *default `Click.RealBody`*  
  What a mouse click does while the camera is out. Your body is not where the camera is, so a plain click would swing at whatever is in front of the camera, which is usually thin air. Ignore drops the click entirely; Real Body mines and uses where your actual character is looking, which is what you would get with the camera closed.
- `hold-to-mine` — *default `true`, hidden until enabled*  
  Hold left click to mine from your real character's crosshair, and stop the moment you let go. Off ignores left click entirely while the camera is out.
- `hold-to-use` — *default `true`, hidden until enabled*  
  Hold right click to use whatever you are holding, from your real character rather than the camera. Held is held, exactly as with the camera closed: food keeps being eaten until it is finished or you let go, a bow keeps drawing, a shield stays up, and rockets keep firing while you fly the camera around.
- `hold-on-ladders` — *default `true`*  
  Keep your character where it is on a ladder, vine or chain of cave vines while the camera is out, instead of sliding down it. Your body gets no keys while you fly the camera, and on a ladder no keys means slipping — this holds sneak for it there, the same thing you would do yourself. If you were climbing when you opened the camera it keeps climbing; scaffolding is left alone, since sneaking on it takes you down.
- `smoothing` — *default `0.05`*  
  How much the camera eases into a start and out of a stop. A little takes the jerkiness off without making it feel like it is floating; 0 is instant, the way Meteor moves.
- `fly-toward-crosshair` — *default `true`*  
  Move along the direction you're actually looking, so looking down and holding forward takes you down. Off = stay level and only rise/fall with jump and sneak.
- `look-sensitivity` — *default `0.15`*  
  Mouse sensitivity for steering the camera.
- `scroll-speed` — *default `true`*  
  Scroll the mouse wheel to change fly speed live (like Meteor's freecam).
- `scroll-step` — *default `1.1`, hidden until enabled*  
  How much each scroll notch multiplies the speed.
- `keep-inputs` — *default `false`*  
  Lock the attack/use you held on entry so you keep mining/using at your character's view.
- `mine-at-character` — *default `true`*  
  A mouse press in freecam mines/interacts where your CHARACTER looks, not the camera.

**Extras**

- `reload-chunks` — *default `false`*  
  Reload all chunks when freecam toggles (fixes render gaps).
- `show-hands` — *default `true`*  
  Stay in first person so your hands/held item render at the camera. Off forces third person so you see your body.
- `rotate` — *default `false`*  
  Rotate your character's body to follow the camera direction.
- `keep-sneaking` — *default `false`*  
  Hold the player sneaking the whole time so it can't walk off an edge.
- `allow-pathing` — *default `false`*  
  Don't lock movement keys, so Baritone / the player can still path while the camera flies free.

**Follow chunks**

- `follow-chunks` — *default `false`*  
  Move the client's chunk centre with the camera and widen the load distance as you fly out, so terrain keeps showing far from your body.
- `chunk-distance` — *default `12`, hidden until enabled*  
  Chunks to keep around the camera before the centre moves half way toward it.


### jumps++

High / long / air / auto jump in one module, and no jump delay.

**General**

- `high-jump` — *default `false`*  
  Jump higher than normal.
- `jump-power` — *default `0.7`, hidden until enabled*  
  How high the high-jump goes.
- `long-jump` — *default `false`*  
  Jump further forward.
- `long-power` — *default `1.2`, hidden until enabled*  
  How far the long-jump goes.
- `air-jump` — *default `false`*  
  Allow jumping again in mid-air.
- `auto-jump` — *default `false`*  
  Jump automatically whenever possible.

**No jump delay**

- `no-jump-delay` — *default `false`*  
  Cut the short wait the game makes you take between jumps while you hold jump.
- `jump-cooldown` — *default `0`, hidden until enabled*  
  Ticks to wait between jumps instead of the normal 10.
- `jump-variance` — *default `0`, hidden until enabled*  
  Add up to this many random ticks to each wait, so the rhythm is not exact.


### mirror++

Copy another player — with them, or a set time behind along their path — walking, jumping, sneaking, flying, pearling and getting on and off boats, minecarts and mounts with them. Start with .mirror <player> or .shadow <player> [seconds].

**Modes** — Mirror, Shadow

**General**

- `mode` — *default `Mode.Mirror`*  
  Mirror stays with the player and copies them as they go. Shadow copies them a set time behind, along the exact path they took.
- `player` — *default `""`*  
  Who to copy. Set by .mirror <player> and .shadow <player>.
- `delay` — *default `1.0`, hidden until enabled*  
  How far behind them Shadow follows, in seconds of their path.
- `pause-when-you-move` — *default `true`*  
  Pressing a movement key yourself pauses the copying until you let go, so you can always take back control.
- `lost-after` — *default `30`*  
  Seconds the player can be out of sight before copying stops. Until then you carry on along their path to where they were last seen.

**Moving**

- `baritone-catch-up` — *default `true`*  
  When the spot you are copying is further away than catch-up-distance, let Baritone walk you to it, around walls and obstacles. It only walks: no breaking or placing blocks, no bucket drops, no parkour jumps, and your own Baritone settings come back when you stop. Off, you head for their path and walk it the whole way.
- `catch-up-distance` — *default `3`, hidden until enabled*  
  How far away the spot you are copying can be before Baritone takes over to get you there. Within two blocks, direct movement fine-aligns to the same position before copying.
- `copy-look` — *default `true`*  
  Look where they looked when you are with them, moving sideways or backwards as needed like you would yourself. Off, you look where you are walking.
- `turn-speed` — *default `30`*  
  The most your view turns in one tick, in degrees. Lower looks calmer; higher keeps up with sharp turns.
- `copy-pearls` — *default `true`*  
  Throw an ender pearl where they threw one, aimed the way they aimed, from your offhand or hotbar, then wait for it to land. Only ever when they did; with no pearls you make your own way to where they landed.

**Flying**

- `elytra` — *default `true`*  
  Fly when they fly: jump and open your elytra where they took off, and steer along their flight path. Needs an elytra on; without one Baritone walks underneath them.
- `copy-rockets` — *default `true`, hidden until enabled*  
  Fire a rocket where they fired one, from your offhand or hotbar, switching back afterwards. Only ever when they did.

**Vehicles**

- `copy-vehicles` — *default `true`*  
  Get on when they get on a boat, minecart, horse, donkey, mule, camel, pig, strider or happy ghast, and off when they get off. With a free seat in theirs you ride with them; otherwise you take a free one of the same kind and drive it along their path. Horses need to be tame and saddled, pigs and striders need their stick in your hotbar, happy ghasts a harness.
- `vehicle-range` — *default `8`, hidden until enabled*  
  How far from you (Mirror) or from where they got on (Shadow) to look for a free one of the kind they are on.
- `place-boats-and-carts` — *default `true`, hidden until enabled*  
  When they take a boat or a minecart and there is no free one near you, put down one of yours from the hotbar: a boat on the water, or ice, nearest their path; a minecart on the nearest rail.
- `pick-up-after` — *default `true`, hidden until enabled*  
  When they break their boat or minecart after getting off, to take it with them, break the one mirror++ put down for you and pick it up. It never touches any other.


### movement-extras++

GUI-move / entity-control / slippy / reverse-step / air stuck / anti trap / boat fly / entity speed in one module.

**Modes** — Shama, Meteor

**General**

- `gui-move` — *default `false`*  
  Keep moving while a screen is open.
- `entity-control` — *default `false`*  
  Steer the entity you're riding.
- `slippy` — *default `false`*  
  Make movement slippery like ice.
- `slip-amount` — *default `1.5`, hidden until enabled*  
  How slippery movement is.
- `reverse-step` — *default `false`*  
  Step down off edges smoothly instead of falling.

**Air stuck**

- `air-stuck (risky)` — *default `false`*  
  Freezes you in place, even mid-air: no movement and no movement packets go out. Servers notice a player that stops sending them.
- `air-stuck-key` — *default `Keybind.none()`*  
  Key that turns air stuck on and off while this module is on.

**Anti trap**

- `anti-trap` — *default `false`*  
  Lets you escape from armor stands and chest minecarts by removing them on your side.
- `remove-existing` — *default `true`, hidden until enabled*  
  Clear the ones already around you when anti trap turns on.
- `prevent-spawn` — *default `true`, hidden until enabled*  
  Remove new ones the moment they appear.
- `armor-stands` — *default `true`, hidden until enabled*  
  Treat armor stands as traps.
- `chest-minecarts` — *default `true`, hidden until enabled*  
  Treat chest minecarts as traps.

**Boat fly**

- `boat-fly` — *default `false`*  
  Turn the boat you are riding into a plane: the movement keys steer, jump rises and sprint sinks. How long it holds up depends on the server's anti-cheat.
- `boat-fly-engine` — *default `VehicleEngine.Shama`, hidden until enabled*  
  Shama flies any vehicle you ride, cancels horse jumps and has an anti fly kick. Meteor is Meteor's boat fly: boats only, no anti kick.
- `boat-fly-speed` — *default `10`, hidden until enabled*  
  Horizontal speed, blocks a second.
- `boat-fly-vertical-speed` — *default `6`, hidden until enabled*  
  How fast jump and sprint move you up and down, blocks a second.
- `boat-fly-fall-speed` — *default `0`, hidden until enabled*  
  How fast you sink when you press nothing, blocks a second. Meteor's own default was 0.1.
- `boat-fly-anti-kick` — *default `true`, hidden until enabled*  
  Dip the vehicle now and then so the server does not kick you for flying. Shama engine only.
- `boat-fly-anti-kick-delay` — *default `40`, hidden until enabled*  
  Ticks between anti fly kick dips.
- `boat-fly-cancel-server-packets` — *default `false`, hidden until enabled*  
  Ignore the server's vehicle position corrections while boat fly is on. Can leave you out of step with the server.

**Entity speed**

- `entity-speed` — *default `false`*  
  Ride faster: sets the horizontal speed of the animal or vehicle you are steering. How much you get away with depends on the server's anti-cheat.
- `entity-speed-engine` — *default `VehicleEngine.Shama`, hidden until enabled*  
  Shama works on any vehicle you steer, boats included. Meteor is Meteor's entity speed: living mounts only, and jump and sprint fly a happy ghast up and down.
- `entity-speed-speed` — *default `10`, hidden until enabled*  
  Horizontal speed, blocks a second.
- `entity-speed-only-on-ground` — *default `false`, hidden until enabled*  
  Only speed up while the mount stands on a block.
- `entity-speed-in-water` — *default `true`, hidden until enabled*  
  Also speed up while the mount is in water. Meteor's own default was off.


### noclip++

Lets you move freely through blocks. Works where the server doesn't correct your position (own worlds and lenient servers).

**Modes** — Flying, Motion

**General**

- `mode` — *default `Mode.Flying`*  
  Flying uses the creative-flight state to make phasing stick (most reliable). Motion only sets the noClip flag and drives velocity, never touching the ability flag — lighter, and some servers react to it differently.
- `speed` — *default `0.3`*  
  Horizontal move speed (blocks/tick).
- `vertical-speed` — *default `0.3`*  
  Up/down speed for jump/sneak (blocks/tick).
- `fly` — *default `true`*  
  Hold your altitude and fly freely while phasing (no falling). Turn off to let gravity/auto-descend take over.
- `auto-descend` — *default `false`*  
  Sink straight down through blocks automatically, no need to hold sneak. Good for dropping through a floor. Ignored while fly is on unless you also press sneak.

**Boat noclip**

- `boat-noclip (risky)` — *default `false`*  
  Fly the boat you are riding through blocks and entities: forward and the side keys steer, jump rises, sprint sinks. The moves are paced to what the server accepts, with lava protection and an anti fly kick. Works on servers, unlike the player noclip above.
- `boat-speed` — *default `10`, hidden until enabled*  
  Boat speed in open air, blocks a second.
- `boat-speed-inside-blocks` — *default `5`, hidden until enabled*  
  Boat speed while passing through blocks, blocks a second.
- `boat-vertical-speed` — *default `6`, hidden until enabled*  
  How fast jump and sprint move the boat up and down, blocks a second.
- `boat-fall-speed` — *default `0`, hidden until enabled*  
  How fast the boat sinks when you press nothing, blocks a second.
- `lava-protection` — *default `true`, hidden until enabled*  
  Stop the boat before it moves into lava.
- `anti-fly-kick` — *default `true`, hidden until enabled*  
  Dip the boat now and then so the server does not kick you for flying.
- `anti-kick-delay` — *default `40`, hidden until enabled*  
  Ticks between anti fly kick dips.


### reverse-step++

Fall down small ledges instantly.

**General**

- `fall-speed` — *default `3.0`*  
  Downward speed applied when dropping (blocks/tick).
- `fall-distance` — *default `3.0`*  
  Only trigger when ground is within this many blocks below.
- `vehicles` — *default `false`*  
  Also affect vehicles you're riding.


### snap-tap++

When you hold two opposite movement keys at once, the most recently pressed one wins instead of both cancelling out.

**General**

- `left-right` — *default `true`*  
  Apply it to strafing (A / D).
- `forward-back` — *default `true`*  
  Apply it to forward / back (W / S).
- `release-restores` — *default `true`*  
  When you let go of the newer key while still holding the older one, snap straight back to the older direction instead of stopping.


### speed++

Move faster than normal. How much you can get away with depends on the server's anti-cheat.

**Modes** — Simple, Bhop, Strafe, Sprint, YPort, OnGround, Hop

**General**

- `mode` — *default `Mode.Simple`*  
  How speed is applied, each defeating different checks: Simple (scale velocity), Bhop (auto-jump), Strafe (steer to keys), Sprint (force-sprint + scale), YPort (tiny per-tick hop so ground-friction checks don't apply), OnGround (scale but report grounded), Hop (continuous micro-jumps). Which survives depends on the server's anticheat — try a few.
- `speed` — *default `0.4`*  
  Target horizontal speed in blocks/tick.
- `ground-only` — *default `false`*  
  Only boost while on the ground (less obvious, fewer anti-cheat flags than air-speed).
- `sprint-only` — *default `false`*  
  Only boost while you're sprinting.


### travel++

Baritone takes you to a position — straight there, or through the Nether along the highways, mining through or digging the highway out as it goes. Or fly there with the elytra autopilot, which lands, repairs, eats and restocks on the way.

**Modes** — Overworld, Nether

**Modes** — Auto, Overland, ThroughNether

**General**

- `x` — *default `0`*  
  Where you are going: X. Set it here or with .travel <x> <z>.
- `z` — *default `0`*  
  Where you are going: Z.
- `use-y` — *default `false`*  
  Arrive at an exact height as well. Off, any height in that column counts as arrived.
- `y` — *default `64`, hidden until enabled*  
  Where you are going: Y, when use-y is on.
- `coords-in` — *default `Coords.Overworld`*  
  Which dimension the position is written in. Overworld coordinates are reached through the Nether at an eighth of their size; Nether coordinates are where the trip ends.

**Route**

- `route` — *default `Route.Auto`*  
  How an overworld trip gets there. Overland walks the whole way. Through-nether goes in at the nearest portal and out at one near the destination. Auto goes through the Nether when the trip is longer than nether-above. Starting in the Nether, the trip always stays in it until the end.
- `nether-above` — *default `1000`, hidden until enabled*  
  With route on Auto, overworld trips longer than this many blocks go through the Nether.
- `portal-search` — *default `256`*  
  How far around you to look for a nether portal to go in by, in blocks. If none is loaded that close, Baritone heads for the nearest one it remembers seeing.
- `exit-radius` — *default `96`*  
  How far from the Nether end of the trip a portal may be and still be used to come out. With none that close it stops and tells you where you are, so you can build one; walk into it and the trip carries on.

**Highways**

- `use-highways` — *default `true`*  
  In the Nether, travel along the highways rather than in a straight line: on at the spot nearest you, along, and off nearest the destination — changing highways at 0, 0 when that is shorter.
- `diagonals` — *default `true`, hidden until enabled*  
  Use the four diagonal highways as well as the four on the axes.
- `highway-y` — *default `120`, hidden until enabled*  
  The height you walk at on the highways: your feet, not the floor. 120 is the usual height for dug Nether highways; check what your server uses.
- `highway-min` — *default `500`, hidden until enabled*  
  Nether trips shorter than this many blocks go straight there; getting on and off a highway is not worth it for a short hop.
- `highway-preference` — *default `2.0`, hidden until enabled*  
  How much a block walked off the highways counts against one walked on them. At 1 the shortest way wins even if it barely uses a highway. At 2 a block of open Nether is worth two of highway, which keeps you on the highways unless they really are the long way round.
- `waypoint-gap` — *default `64`, hidden until enabled*  
  How far apart the points Baritone is sent to along a highway are. Closer keeps it on the highway; further lets it plan longer stretches at once.

**Mining**

- `mine-through` — *default `true`*  
  Let Baritone break blocks in its way. Off, it only walks where it can already walk.
- `pillar-and-bridge` — *default `true`*  
  Let Baritone place throwaway blocks from your inventory to climb up or cross gaps. Getting up to highway height in the Nether usually needs it.
- `highway-mine` — *default `false`, hidden until enabled*  
  Dig the highway tunnel out as you go: every stretch is mined to the full width and height below before you walk it, rather than Baritone opening only a one-by-two path for itself. Slower, and it uses up your pickaxe; it leaves a proper highway behind you.
- `tunnel-width` — *default `3`, hidden until enabled*  
  How wide the dug highway is, centred on the highway's line. Diagonal tunnels are always at least two wide, or you could not walk them.
- `tunnel-height` — *default `3`, hidden until enabled*  
  How tall the dug highway is, from your feet up.

**Behaviour**

- `smooth-turning` — *default `true`*  
  Have Baritone turn your head gradually rather than snapping to each new direction.
- `stop-on-arrival` — *default `true`*  
  Switch this module off once you get there.
- `sound` — *default `true`*  
  Chime when you arrive, and when the trip needs you to do something.
- `stuck-after` — *default `45`*  
  Seconds without real progress before the current goal is handed to Baritone again. After three tries without progress a point on the way is skipped; the destination itself is never skipped — the trip stops and tells you instead.

**Elytra autopilot**

- `elytra-autopilot` — *default `false`*  
  Fly there with an elytra and rockets instead of walking with Baritone, then land at the target. Repairs the elytra with XP, eats, and buys rockets and XP bottles from /ah on the way. Overworld and End only.
- `elytra-target` — *default `""`, hidden until enabled*  
  Where to fly, as x z (12k -3.5k works too). Leave it empty to fly to x and z above.
- `cruise-altitude` — *default `290`, hidden until enabled*  
  Height to cruise at.
- `repair-with-xp` — *default `true`, hidden until enabled*  
  Repair the elytra with XP bottles when it runs low.
- `buy-rockets` — *default `true`, hidden until enabled*  
  Buy rockets from /ah when you run low.
- `rocket-stacks` — *default `3`, hidden until enabled*  
  How many stacks of rockets to buy each time.
- `rocket-price` — *default `"60k"`, hidden until enabled*  
  Most to pay for a stack of 64 rockets, e.g. 60k.
- `buy-xp` — *default `true`, hidden until enabled*  
  Buy XP bottles from /ah when you run low.
- `xp-stacks` — *default `2`, hidden until enabled*  
  How many stacks of XP bottles to buy each time.
- `xp-price` — *default `"450k"`, hidden until enabled*  
  Most to pay for a stack of 64 XP bottles, e.g. 450k.
- `trip-spend-limit` — *default `"2m"`, hidden until enabled*  
  Most to spend on the whole trip, e.g. 2m. 0 means no limit.
- `disconnect-on-arrival` — *default `true`, hidden until enabled*  
  Leave the server when you arrive.
- `status-line` — *default `true`, hidden until enabled*  
  Show a status line above the hotbar while flying.


### trident-boost++

Riptide-launch in any conditions with a trident, or let real riptide work out of water and charge faster.

**General**

- `power` — *default `2.5`*  
  Strength of the effect.

**Trident util**

- `trident-util` — *default `false`*  
  Use riptide out of water and charge tridents faster, the normal way through the game.
- `charge-scale` — *default `0`, hidden until enabled*  
  Share of the normal charge time a throw or riptide needs. 0 needs almost none.
- `no-water` — *default `true`, hidden until enabled*  
  Allow riptide without water or rain.


## Player

Things that act on your own character — mining, building, inventory, interaction.

### auto-sign++

Copies your first sign's text onto every sign after.

**General**

- `front` — *default `true`*  
  Write on the front side of the sign.


### autoer++

Auto-tool + auto-mount (and more) in one module.

**General**

- `auto-tool` — *default `true`*  
  Swap to the best tool for the block you're mining.
- `auto-mount` — *default `false`*  
  Mount the nearest rideable animal you look at.
- `auto-weapon` — *default `false`*  
  Swap to your best sword/axe when attacking a mob.
- `auto-shear` — *default `false`*  
  Shear nearby wooly sheep (needs shears in hand).
- `auto-breed` — *default `false`*  
  Feed nearby breedable animals with the food you're holding.
- `auto-fish` — *default `false`*  
  Auto-reel and recast when a fish bites.
- `mount-bypass` — *default `false`*  
  Force-mount the animal you look at even if you have a vehicle already / server quirks.
- `auto-smelter` — *default `false`*  
  With a furnace open: auto-collect finished output and top up coal fuel.
- `auto-brewer` — *default `false`*  
  With a brewing stand open: auto-collect finished potions and top up blaze powder fuel.
- `auto-nametag` — *default `false`*  
  Name-tag nearby un-named animals (needs a name tag in hotbar).
- `auto-armor` — *default `false`*  
  Equip the best armor from your inventory into empty armor slots.

**Legit auto tool**

- `legit-auto-tool` — *default `false`*  
  Use this instead of auto-tool above: it only changes your hotbar slot like a player, with a short delay, knows DonutSMP shard pickaxes and drills, and goes back to your slot when you stop mining.
- `drill-instabreak` — *default `true`, hidden until enabled*  
  Switch to a netherite pickaxe or shard pickaxe when it breaks the block instantly.
- `switch-delay` — *default `true`, hidden until enabled*  
  Wait 2 ticks before each switch, like a player would.


### home-utils++

Save/goto named coordinate homes; optional auto-walk, and a key that copies the coordinates you look at.

**Modes** — Looked_At, Own_Position

**Modes** — Spaces, Commas, Y, Z"), Tp_Command

**General**

- `name` — *default `"base"`*  
  Name for save/goto/remove.
- `walk-to-home` — *default `false`*  
  Hold forward toward the current home until you arrive.

**Coord snapper**

- `coord-snapper` — *default `false`*  
  Copy the coordinates of the block you are looking at, or the one you stand on, to your clipboard with one key, and optionally post them to a Discord webhook.
- `snap-key` — *default `Keybind.none()`, hidden until enabled*  
  Key that copies the coordinates.
- `snap-target` — *default `CsTarget.Looked_At`, hidden until enabled*  
  Looked At copies the block under your crosshair (works with freecam); Own Position copies where you stand.
- `snap-range` — *default `256`, hidden until enabled*  
  How far to look for the block you are aiming at.
- `snap-stop-at-fluids` — *default `false`, hidden until enabled*  
  Stop at water and lava instead of looking through them.
- `snap-format` — *default `CsFormat.Spaces`, hidden until enabled*  
  How the coordinates are written: X Y Z, X, Y, Z, or a /tp command.
- `snap-include-dimension` — *default `true`, hidden until enabled*  
  Add the dimension (Overworld, Nether, End) to what is copied.
- `snap-confirm` — *default `true`, hidden until enabled*  
  Say in chat what was copied.
- `snap-webhook` — *default `false`, hidden until enabled*  
  Also post the coordinates to a Discord webhook.
- `snap-webhook-url` — *default `""`, hidden until enabled*  
  Discord webhook URL to post to.


### instant-mine++

Break blocks far faster, with several methods to choose from (speed multiplier, packets, abort, sequenced, or an area nuker). Strength depends on the server.

**Modes** — Multiplier, Packet, Abort, Vanilla, Sequenced, Nuker, SpeedMine

**General**

- `mode` — *default `Mode.Multiplier`*  
  Multiplier scales break speed. Packet/Abort fire raw destroy packets. Vanilla only removes break delay. Sequenced uses the game's own sequenced break (accepted where raw packets are dropped). Nuker breaks everything in radius+reach at once. SpeedMine ramps break speed up the longer you hold attack on the same block.
- `speed-percent` — *default `100`, hidden until enabled*  
  100 = instant (default), 0 = normal speed, -500 = 5x slower.
- `nuker-radius` — *default `2`, hidden until enabled*  
  Nuker: block radius around you to break each tick. Kept within reach. Higher = far more packets (kick risk).
- `no-break-delay` — *default `true`*  
  Remove the cooldown between block breaks so mining is continuous. Works in singleplayer and on servers.


### invisibility++

Turns you invisible to other players and mobs. How complete the invisibility is depends on the server.

**General**

- `client-self` — *default `true`*  
  Render yourself invisible on your own screen (cosmetic; doesn't affect what others see).
- `true-invisible` — *default `true`*  
  In your own world, apply real invisibility server-side so mobs and other players in your world can't see you. No effect on real servers.
- `hide-equipment` — *default `true`*  
  Also hide your armor and held items from other players, so invisibility doesn't give you away by showing floating gear. How well this holds up depends on the server.


### miner++

Mines for you — vein mining, fast packet mining, or a wide excavator, all in one module, plus anti ghost block and an area miner.

**General**

- `vein-miner` — *default `true`*  
  Break all connected same-type blocks around the target.
- `packet-mine` — *default `false`*  
  Fire raw start+stop destroy packets (instant on lenient servers).
- `excavator` — *default `false`*  
  Break every block in a radius around the target (nuker-style area).
- `infinity-miner` — *default `false`*  
  Auto-hold mine on whatever block you look at (no need to hold click).
- `radius` — *default `3`*  
  Vein/excavator search radius.
- `blocks-per-tick` — *default `16`*  
  Max blocks to send per tick (kick safety).

**Area miner**

- `area-miner` — *default `false`*  
  Mine out everything between two corners, top layer first, walking and turning by hand like a player. A DonutSMP Shard pickaxe cuts 3x3 where the whole cut stays inside the area; blocks holding back lava or water are left. With no corners set, you pick them by hitting two blocks. Turns itself off when the area is clear.
- `area-corner-1` — *default `""`, hidden until enabled*  
  First corner of the area, as x y z. Empty to pick it with a click.
- `area-corner-2` — *default `""`, hidden until enabled*  
  Second corner of the area, as x y z. Empty to pick it with a click.
- `area-select-with-clicks` — *default `false`, hidden until enabled*  
  Clear both corners and pick them again by hitting two blocks. Turns the area miner on if it is off.
- `area-corner-1-at-feet` — *default `false`, hidden until enabled*  
  Set corner 1 to the block you stand on.
- `area-corner-1-at-crosshair` — *default `false`, hidden until enabled*  
  Set corner 1 to the block you look at.
- `area-corner-2-at-feet` — *default `false`, hidden until enabled*  
  Set corner 2 to the block you stand on.
- `area-corner-2-at-crosshair` — *default `false`, hidden until enabled*  
  Set corner 2 to the block you look at.
- `area-use-shard` — *default `true`, hidden until enabled*  
  Use a DonutSMP Shard pickaxe (3x3) wherever the whole cut stays inside the area.
- `area-eat` — *default `true`, hidden until enabled*  
  Eat when hungry.
- `area-mend` — *default `true`, hidden until enabled*  
  Mend the pickaxe with XP bottles when it gets worn.
- `area-mend-below` — *default `150`, hidden until enabled*  
  Durability left at which to stop and mend.
- `area-pause-in-menus` — *default `true`, hidden until enabled*  
  Pause while a menu is open.
- `area-show-area` — *default `true`, hidden until enabled*  
  Outline the area and the block being mined.
- `area-chat-feedback` — *default `true`, hidden until enabled*  
  Say what the area miner is doing in chat.

**Anti ghost block**

- `anti-ghost-block` — *default `false`*  
  A block you break stays visible until the server confirms the break, and mining waits on it, so you never end up with invisible ghost blocks. Works with normal mining; untick the methods above to use it on its own. Off in singleplayer.


### nbt-adder++

Copy item NBT by middle-click and apply custom NBT/components to held items (creative). Java component-system equivalent of Horion's NBT editor.

**General**

- `middle-click-copy` — *default `true`*  
  Middle-click an item in any inventory to copy its full NBT to the clipboard.
- `custom-nbt` — *default `""`*  
  Component SNBT to apply with apply-key. Blank = use whatever you last middle-clicked / your clipboard.
- `apply-key` — *default `Keybind.fromKey(GLFW.GLFW_KEY_N)`*  
  Apply the NBT to the item in your hand (creative only).


### no-break-delay++

Removes the cooldown between breaking blocks. Mine continuously with no pause.

*No settings.*

### no-cooldown++

Removes the attack-swing delay and item cooldowns (like ender pearls) so you can act back-to-back. Strength depends on the server.

**General**

- `attack-cooldown` — *default `true`*  
  Always swing at full charge — no hit-swing delay between attacks.
- `item-cooldown` — *default `true`*  
  Clear item use cooldowns — ender pearl, chorus fruit, etc. can be used with no delay.


### portal-inv++

Access your inventory during portal transit loading.

**General**

- `auto-open` — *default `false`*  
  Open the inventory the moment portal transit starts, without pressing a key.


### reach++

Extends attack range with selectable targeting. Rejected by strict server anti-cheats.

**Modes** — Crosshair, Nearest, LowestHealth, LowestArmor, Random

**Modes** — None, Client, Silent

**General**

- `target-priority` — *default `Target.Crosshair`*  
  Crosshair = only what you aim at; others auto-select within range.
- `rotation` — *default `Rotation.None`, hidden until enabled*  
  None = don't aim; Client = turn your view; Silent = send look packets only (server sees the aim, camera stays put).
- `range` — *default `5.0`*  
  Attack range in blocks (vanilla is ~3).
- `auto-attack` — *default `false`*  
  Automatically attack the selected target within range.
- `hard-cap` — *default `false`*  
  Also raise the vanilla attack-range attribute directly (in addition to the extended-range targeting above), for servers that read that attribute instead of just validating hit distance.
- `attack-delay` — *default `10`, hidden until enabled*  
  Ticks between auto-attacks (lower = faster).
- `players-only` — *default `false`*  
  Only target players.


### schematic-builder++

Builds a litematica schematic through the ordinary placement path — real rotations eased into rather than snapped to, real faces, scaffolding instead of blocks floating on nothing, and a pace that wanders and tires. Can let Baritone do the walking while every block still goes down by hand. The engine setting also has a layer builder and easy place, which work on your Litematica placements.

**Modes** — Manual, Baritone

**Modes** — Shama, Layers, Easy_Place

**General**

- `engine` — *default `Engine.Shama`*  
  Shama builder reads a .litematic file and places by hand. Layer builder builds the active Litematica placement layer by layer, buying blocks on the DonutSMP auction house, walking with Baritone and climbing on leaves. Easy place is a printer: it places what the active Litematica placements are missing. Layer builder and Easy place need Litematica installed: without it they show as needing Litematica and cannot be picked.
- `schematic` — *default `"build.litematic"`*  
  File to build, from the schematics folder in your Minecraft directory. Include the .litematic on the end. Litematica writes there by default, so anything you have saved should already be sitting in it.
- `reload` — *default `false`*  
  Read the file again. Turn this on after changing the name above, or after editing the schematic — it switches itself back off once the file is in.
- `origin-at-me` — *default `true`*  
  Put the corner of the schematic where you are standing when it loads. Off uses the coordinates saved inside the file, which is what you want if the schematic was cut from this world in the first place.

**Pace**

- `delay` — *default `4`*  
  Ticks between placements, before any variation. Around 4 is a brisk but believable rate; 2 is faster than most people can click steadily.
- `variation` — *default `40`*  
  How much that delay wanders, as a percent. Nobody places blocks on a metronome, and a perfectly even interval is one of the easiest things to spot in a packet log.
- `pauses` — *default `true`*  
  Stop occasionally for a moment, the way somebody does when they look at what they are doing. Long unbroken runs of placements at a steady rate are what a printer looks like.
- `pause-chance` — *default `3`, hidden until enabled*  
  Roughly how often to stop, as a percent chance per placement.
- `pause-length` — *default `20`, hidden until enabled*  
  How long a pause lasts, in ticks. It varies either side of this.

**Aiming**

- `send-rotations` — *default `true`*  
  Actually turn towards each block before placing it. This is the single most important thing here: a placement that arrives while you are facing somewhere else is the clearest possible sign of a printer, and most anarchy checks look for exactly that.
- `aim-noise` — *default `2.5`, hidden until enabled*  
  How far the aim wanders off centre each time, in degrees. Hitting the exact centre of a block face every single time is not something a hand does.
- `smooth-turning` — *default `true`, hidden until enabled*  
  Turn towards each block over several ticks instead of snapping to it. A head that jumps instantly from one exact angle to the next is the thing rotation checks are built to notice, and easing between them costs nothing but a few ticks.
- `turn-speed` — *default `22`, hidden until enabled*  
  How far the aim can move in one tick, in degrees. Lower looks more deliberate and builds more slowly; higher gets closer to snapping.
- `overshoot` — *default `true`, hidden until enabled*  
  Go slightly past the block and settle back, the way a hand does when it moves quickly. Landing exactly on target every time, from any distance, is not something a mouse produces.
- `packet-rotations (risky)` — *default `false`, hidden until enabled*  
  Turn only the server's idea of where you are looking and leave your screen still. It does that by sending a look packet of its own on top of the game's normal movement packet, and timer checks on anarchy servers count exactly that, so it is off by default. With it off your view turns for real and the game's own packet carries the aim, one movement packet a tick like normal play.
- `vary-face` — *default `true`*  
  When more than one neighbouring face would work, pick between them rather than always taking the same one. A build placed entirely off one face has a signature you can see in the packets.
- `vary-hit-spot` — *default `true`*  
  Aim at a different point within the face each time instead of dead centre. Cheap, and it removes another repeating number from every placement you send.
- `reach` — *default `4.2`*  
  How far away a block can be and still be placed. Vanilla allows a little under five, and going past that is rejected outright by most servers, so this stays inside it.

**Support**

- `scaffolding` — *default `true`*  
  Where the schematic wants a block with nothing to place it against, put a temporary block underneath first. This is the honest way to build into open air — the alternative is asking the server to accept a block floating on nothing, which is what gets printers caught. If there is nothing to scaffold with, it simply builds the rest and comes back.
- `remove-scaffolding` — *default `true`, hidden until enabled*  
  Take the temporary blocks back out once the parts they were holding up are finished. Only the ones this module put down are touched, so it can never eat its own work.
- `skip-if-no-support` — *default `true`, hidden until enabled*  
  With scaffolding off, leave anything that has nothing to place against rather than trying anyway. Trying anyway is the easy-place behaviour this module exists to avoid.

**Mistakes**

- `misclicks` — *default `true`*  
  Occasionally fumble one and take an extra moment before trying again. A build that goes down without a single hesitation over thousands of blocks is not something a person produces, and the cost is a handful of wasted ticks.
- `misclick-chance` — *default `2`, hidden until enabled*  
  How often that happens, as a percent.
- `fatigue` — *default `true`*  
  Slow down gradually over a long build, then recover after a pause. People do not hold the same rate for an hour, and a constant one across thousands of placements stands out more than any single packet does.
- `attempts` — *default `3`*  
  How many times to try one position before setting it aside. Retrying forever is what makes a stuck printer obvious, and it never fixes anything.
- `come-back-later` — *default `true`*  
  Send a position that failed to the back of the queue instead of giving up on it. Most failures are because something else is not built yet, so by the time it comes round again the problem has usually solved itself.
- `fix-wrong-blocks` — *default `false`*  
  Break and replace anything already standing where the schematic wants something else. Off builds around whatever is in the way, which is safer on a server where breaking is watched.
- `report` — *default `true`*  
  Say in chat what was placed, what was skipped and why, as it goes.

**Walking**

- `movement` — *default `Walk.Manual`*  
  How you get around the build. Manual leaves the walking to you and builds whatever comes within reach. Baritone uses Baritone's pathfinding to take you to the next unfinished part — lowest layer first, nearest block first, the way its own build command goes about it — then stops, so every block still goes down through the same eased, humanised placement as manual. Baritone never places or breaks anything in the build itself.
- `stop-distance` — *default `3`, hidden until enabled*  
  How close Baritone brings you to the next block before handing back, in blocks. It has to be inside your reach, and a little short of it looks less like a bot parking at the exact limit.
- `let-baritone-bridge (risky)` — *default `false`, hidden until enabled*  
  Allow Baritone to pillar and bridge with its throwaway blocks to reach higher layers. Without it, parts of the build Baritone cannot walk to are skipped with a message. With it, Baritone places those blocks at its own pace rather than through the humanised path — exactly what this module exists to avoid — and they can land inside the build, so it is off by default.

**Render**

- `preview` — *default `true`*  
  Draw what is still to be built.
- `preview-range` — *default `48`, hidden until enabled*  
  How far the preview reaches, in blocks.
- `todo-color` — *default `rgba(90, 190, 255, 60)`, hidden until enabled*  
  Colour for blocks still to place.
- `stuck-color` — *default `rgba(255, 70, 70, 110)`, hidden until enabled*  
  Colour for the ones it gave up on, so you can see what needs a hand.

**Layer builder**

- `layer-buy-from-ah` — *default `true`, hidden until enabled*  
  Buy blocks you are missing from the DonutSMP auction house.
- `layer-max-per-listing` — *default `"10m"`, hidden until enabled*  
  Most to pay for one auction house listing, e.g. 10m.
- `layer-budget` — *default `""`, hidden until enabled*  
  Most to spend in total, e.g. 500m. Empty means no limit.
- `layer-refresh` — *default `1000`, hidden until enabled*  
  How often to refresh the auction house while buying, in milliseconds.
- `layer-climb` — *default `true`, hidden until enabled*  
  Pillar up on leaves to reach high layers.
- `layer-support-leaves` — *default `true`, hidden until enabled*  
  Put leaves under blocks that need support while building.
- `layer-walk` — *default `false`, hidden until enabled*  
  Walk with Baritone between build spots, when Baritone is installed; otherwise the builder's own planner walks.
- `layer-crafter-slots` — *default `true`, hidden until enabled*  
  Set crafters' disabled slots to match the schematic.
- `layer-click-states` — *default `true`, hidden until enabled*  
  Click repeaters and comparators into the schematic's delay and mode.
- `layer-place-water` — *default `true`, hidden until enabled*  
  Place the schematic's water and lava.
- `layer-sell-leftovers` — *default `true`, hidden until enabled*  
  Sell blocks left over afterwards with /sell.
- `layer-keep-totem` — *default `true`, hidden until enabled*  
  Keep a totem in your offhand while building.
- `layer-relog-ghosts` — *default `true`, hidden until enabled*  
  Relog when the world fills with ghost blocks, to get the real ones back.
- `layer-place-tnt` — *default `false`, hidden until enabled*  
  Also place TNT from the schematic.
- `layer-machine-last` — *default `true`, hidden until enabled*  
  Place pistons and observers last, so they do not fire while the build goes up.
- `layer-flip-levers` — *default `true`, hidden until enabled*  
  Flip levers into the schematic's position.
- `layer-relax-facing` — *default `true`, hidden until enabled*  
  When a block cannot be placed facing the right way, place it anyway and fix it later.
- `layer-eat` — *default `true`, hidden until enabled*  
  Eat when hungry.
- `layer-tick-delay` — *default `1`, hidden until enabled*  
  Ticks to wait between placements.
- `layer-chat-feedback` — *default `true`, hidden until enabled*  
  Say what the builder is doing in chat.

**Easy place**

- `easy-all-blocks` — *default `true`, hidden until enabled*  
  Place every missing block, not only the ones you look at.
- `easy-rotation-spoof` — *default `true`, hidden until enabled*  
  Turn your head on the server only, not on your screen, to place blocks facing the right way.
- `easy-max-yaw-change` — *default `120`, hidden until enabled*  
  Most the head may turn in one tick, in degrees.
- `easy-inventory-source` — *default `InventoryPickSourceMode.HOTBAR_ONLY`, hidden until enabled*  
  Where to take blocks from: the hotbar only, or the whole inventory.
- `easy-schematic-only` — *default `true`, hidden until enabled*  
  Only place where the schematic wants a block.
- `easy-tick-delay` — *default `0`, hidden until enabled*  
  Ticks to wait between placements.
- `easy-fov-filter` — *default `false`, hidden until enabled*  
  Only place blocks inside a cone in front of you.
- `easy-draw-fov` — *default `false`, hidden until enabled*  
  Draw the cone.
- `easy-fov-degrees` — *default `60`, hidden until enabled*  
  Width of the cone, in degrees.
- `easy-schematic-aura` — *default `true`, hidden until enabled*  
  Place every missing block within reach around you.
- `easy-aura-range` — *default `4`, hidden until enabled*  
  Reach of the schematic aura, in blocks.
- `easy-hopper-force-facing` — *default `true`, hidden until enabled*  
  Place hoppers facing the way the schematic wants, whatever you look at.
- `easy-baritone-walk` — *default `false`, hidden until enabled*  
  Walk to missing blocks with Baritone, when it is installed.
- `easy-chat-feedback` — *default `true`, hidden until enabled*  
  Say what easy place is doing in chat.
- `easy-debug` — *default `false`, hidden until enabled*  
  Write placement details to the log.


### swing-speed++

Controls how fast your arm swings — a set speed, a fixed duration, or auto-timed to whatever you're doing (mining a block, attacking, or using any item like fireworks). Can also show your 3D arm holding the item and turn your sword into a CS-style knife with inspect animations.

**Modes** — Speed, Custom, Auto

**Modes** — AttackCooldown, CustomTicks

**Modes** — All_Items, Weapons_Tools

**Modes** — None, Butterfly, Karambit, Katana

**Modes** — Classic, Twirl

**Modes** — Swords, Weapons, Any_Item

**Modes** — Slash, Chop, Hook, Spin, Double_Tap, Push

**3D hand**

- `3d-hand` — *default `false`*  
  Show your own arm holding the item in first person: swords, tools, items and blocks.
- `hand-items` — *default `HmItems.All_Items`, hidden until enabled*  
  Which held items get the arm: everything, or only weapons and tools.
- `main-hand` — *default `true`, hidden until enabled*  
  Show the arm for your main hand.
- `off-hand` — *default `true`, hidden until enabled*  
  Show the arm for your off hand.

**CS knife**

- `cs-knife` — *default `false`*  
  Knife skins for your sword and CS-style inspects on a key (F by default). Hold the key to keep the knife spinning.
- `inspect-key` — *default `Keybind.fromKey(70)`, hidden until enabled*  
  Key that plays the inspect animation. Hold it to keep spinning.
- `skin` — *default `WiSkin.Butterfly`, hidden until enabled*  
  Which knife your sword turns into. None keeps the sword and only plays the inspect.
- `inspect-style` — *default `WiStyle.Classic`, hidden until enabled*  
  Inspect animation for items that are not a knife.
- `inspect-items` — *default `WiItems.Swords`, hidden until enabled*  
  Which items can be inspected: swords, swords and other weapons, or anything you hold.
- `inspect-speed` — *default `1`, hidden until enabled*  
  How fast the inspect plays.
- `knife-size` — *default `1`, hidden until enabled*  
  Size of the knife in your hand.
- `show-arm` — *default `true`, hidden until enabled*  
  Draw your own arm holding the knife or tool.
- `deploy` — *default `true`, hidden until enabled*  
  Play the draw animation when you switch to the knife.
- `slash-trail` — *default `true`, hidden until enabled*  
  Leave a glowing trail behind the blade when you swing.
- `trail-length` — *default `0.14`, hidden until enabled*  
  How long the slash trail lasts, in seconds.
- `sparkles` — *default `true`, hidden until enabled*  
  A small sparkle runs along the blade during the inspect.
- `sneak-skips` — *default `true`, hidden until enabled*  
  Holding sneak lets the inspect key go through to the game instead.

**General**

- `mode` — *default `Mode.Speed`*  
  Speed = a multiplier on the normal swing. Custom = fixed ticks. Auto = time to mine the block you look at.
- `speed` — *default `1.0`, hidden until enabled*  
  Swing speed multiplier: duration = round(vanilla / speed). Higher = faster.
- `auto-idle` — *default `AutoIdle.CustomTicks`, hidden until enabled*  
  In Auto, when you are NOT aimed at a block. Custom ticks keeps the swing fast and steady; attack cooldown ties it to your weapon's recharge, which slows the animation right down between hits.
- `swing-ticks` — *default `3`, hidden until enabled*  
  Swing duration in ticks (lower = faster). Vanilla is 6.
- `auto-interact` — *default `true`, hidden until enabled*  
  In Auto mode, swing fast whenever you use or right-click ANY item — fireworks, ender pearls, bows, fishing rods, food, buckets and so on — instead of timing the swing to your attack cooldown.
- `interact-ticks` — *default `3`, hidden until enabled*  
  How fast the swing is when you use an item in Auto mode (lower = faster).
- `auto-cap` — *default `60`, hidden until enabled*  
  Clamp auto swings to at most this many ticks (very hard blocks like obsidian).

**Swing animation**

- `swing-animation` — *default `false`*  
  Replace your first-person swing with a slash, chop, hook, spin, double tap or push.
- `swing-style` — *default `SwStyle.Slash`, hidden until enabled*  
  Which swing to play.
- `swing-tempo` — *default `1`, hidden until enabled*  
  How fast the styled swing plays. Higher is faster.
- `swing-intensity` — *default `1`, hidden until enabled*  
  How far the styled swing moves your hand.
- `swing-offhand` — *default `true`, hidden until enabled*  
  Style your off-hand swing too.
- `swing-combat-only` — *default `false`, hidden until enabled*  
  Only style the swing while you are fighting: a hit in the last 3 seconds, or a player or monster under your crosshair.


### timer++

Speeds up or slows down your game clock, with several styles and fine control.

**Modes** — Constant, Pulse, Ramp, Direct, Packets, Advance, Smart

**General**

- `mode` — *default `Mode.Constant`*  
  Constant/Pulse/Ramp scale the client clock. Direct adds packet spam. Packets is spam-only. Advance sends forward-stepped positions. Smart only spams while you're acting.
- `multiplier` — *default `2.0`, hidden until enabled*  
  Game-speed multiplier for the client-clock modes. >1 faster, <1 slower, 1 = normal.
- `extra-packets` — *default `2`, hidden until enabled*  
  Direct/Packets/Advance/Smart: extra movement packets per tick (per acting-tick for Smart). Higher = more aggressive, more kick risk.
- `pulse-on` — *default `10`, hidden until enabled*  
  Pulse: ticks at the multiplier each cycle.
- `pulse-off` — *default `10`, hidden until enabled*  
  Pulse: ticks at normal speed each cycle.
- `ramp-ticks` — *default `20`, hidden until enabled*  
  Ramp: ticks to ease from normal up to the full multiplier.


### world-extras++

Flamethrower / liquid-fill world helpers.

**General**

- `flamethrower` — *default `false`*  
  Flint-and-steel the block you look at rapidly.
- `liquid-fill` — *default `false`*  
  Place your held bucket liquid at the crosshair.


## Misc

Everything else: rendering, chat, HUD, timing and utilities.

### anti-afk++

Periodic actions to prevent AFK kicks.

**General**

- `jump` — *default `true`*  
  Jump periodically.
- `swing` — *default `false`*  
  Swing your hand.
- `sneak` — *default `false`*  
  Sneak/unsneak quickly.
- `strafe` — *default `false`*  
  Alternate left/right steps.
- `spin` — *default `false`*  
  Continuously rotate your view.
- `spin-speed` — *default `10`, hidden until enabled*  
  How fast to spin while AFK.
- `delay` — *default `20`*  
  Ticks between actions.


### bang++

Hover behind or in front of a player and swing to touch them. Normal mode locks on; Legit mode walks there first.

**Modes** — Normal, Legit

**Modes** — Back, Front

**General**

- `mode` — *default `Mode.Normal`*  
  Normal = instant hover lock with leg swing. Legit = Baritone walks to target first, then you walk/crouch manually.
- `position` — *default `Position.Back`*  
  Whether the animation happens behind or in front of the target.
- `height` — *default `0.2`*  
  Vertical offset from the target's feet. 0.2 puts you at their waist.
- `distance` — *default `0.18`*  
  Extra horizontal distance from the target's hitbox. Added to the contact distance.
- `speed` — *default `1.0`*  
  Swing cycles per second.

**Legit Mode**

- `walk-to-target` — *default `true`, hidden until enabled*  
  In Legit mode, use Baritone to walk to the target before starting the animation.
- `walk-range` — *default `2`, hidden until enabled*  
  How close Baritone gets before the manual animation takes over.
- `crouch-at-contact` — *default `true`, hidden until enabled*  
  In Legit mode, crouch at the moment of contact.


### block-overlay++

A smooth, animated outline and fill on the block you look at, with mining progress, in place of the vanilla outline.

**Modes** — Both, Outline, Fill

**Modes** — Theme, Gradient, Solid, Rainbow

**General**

- `style` — *default `BoStyle.Both`*  
  Draw the outline, the fill, or both.
- `color-mode` — *default `BoColorMode.Theme`*  
  Theme uses Meteor's GUI accent colour; Gradient blends the two colours below; Solid is one colour; Rainbow cycles through the hues.
- `color` — *default `rgba(242, 178, 58, 255)`, hidden until enabled*  
  Main colour.
- `second-color` — *default `rgba(255, 230, 176, 255)`, hidden until enabled*  
  Second colour for Gradient.
- `flow` — *default `true`, hidden until enabled*  
  Let the colours flow around the block over time.
- `fill-opacity` — *default `20`, hidden until enabled*  
  How see-through the fill is, in percent.
- `width` — *default `2`, hidden until enabled*  
  Outline thickness.
- `glow` — *default `true`, hidden until enabled*  
  Soft glow around the outline.
- `smooth` — *default `true`*  
  Glide from block to block instead of jumping.
- `smooth-speed` — *default `16`, hidden until enabled*  
  How fast it glides.
- `mining-progress` — *default `true`*  
  Fill the block up as you mine it.
- `face-only` — *default `false`*  
  Only the face you are looking at, not the whole block.
- `see-through` — *default `false`*  
  Draw it through other blocks.


### book-bot++

Writes the held writable book with your text.

**General**

- `page-text` — *default `"shama"`*  
  Text to put on the page.
- `pages` — *default `50`*  
  How many pages to fill.
- `sign` — *default `false`*  
  Sign the book with a title.
- `title` — *default `"shama"`, hidden until enabled*  
  Title of the book.


### bypass++

Small client-side tweaks that make other modules look more legitimate to anti-cheats.

**General**

- `rotation-smoothing` — *default `true`*  
  How smoothly rotations are applied.
- `max-rotation-step` — *default `35`, hidden until enabled*  
  Max degrees the view may snap per tick.
- `rotation-noise (risky)` — *default `false`*  
  Add a tiny, natural wobble to your aim so it never sits perfectly still or moves in perfectly straight lines — the kind of thing that flags aim-assist.
- `noise-amount` — *default `1.0`, hidden until enabled*  
  How much wobble to add, in degrees (keep it small — 0.5 to 2 feels natural).

**Timing**

- `macro-timing-jitter` — *default `true`*  
  Vary the fixed delays of command macros (chunk reload in anti-anti-esp++, anti-afk++) by up to a fifth either way, so they don't run like clockwork.

**Translation guard**

- `translation-guard` — *default `true`*  
  When a server makes your client fill in a sign or anvil name, keep Meteor's and Shama's own translation keys and key names untranslated, so the server can't use them to tell these mods are installed.


### camera-tweaks++

Custom FOV, view-bob, motion blur and colour grading.

**General**

- `custom-fov` — *default `true`*  
  Force a specific FOV while active.
- `fov` — *default `90`, hidden until enabled*  
  The field-of-view value to force.
- `render-time-fov` — *default `false`, hidden until enabled*  
  Apply the FOV while the game draws instead of changing your FOV option, so values past 110 work, your option is never touched, chunks re-cull for the new view and screen overlays keep their size.
- `no-view-bob` — *default `false`*  
  Disable view bobbing.

**Motion blur**

- `motion-blur` — *default `false`*  
  Adds motion blur when you turn.
- `blur-strength` — *default `50`, hidden until enabled*  
  How much of the last frame is kept (%).

**Color grading**

- `color-grading` — *default `false`*  
  Adds colour, contrast and a vignette to the world.
- `vibrance` — *default `35`, hidden until enabled*  
  Boosts dull colours more than already-bright ones.
- `contrast` — *default `8`, hidden until enabled*  
  Pushes darks darker and lights lighter.
- `brightness` — *default `3`, hidden until enabled*  
  Overall exposure.
- `warmth` — *default `15`, hidden until enabled*  
  Positive is warmer (orange), negative is cooler (blue).
- `vignette` — *default `30`, hidden until enabled*  
  Darkens the corners of the screen.


### chat-extras++

Chat spam + proximity message-aura, and a /tpa or /tpahere macro.

**General**

- `repeat-message` — *default `false`*  
  Repeat a chat message automatically.
- `spam-message` — *default `"shama on top"`, hidden until enabled*  
  The message to repeat.
- `spam-delay` — *default `200`, hidden until enabled*  
  Ticks between spam messages.
- `message-aura` — *default `false`*  
  Send a message when a player comes near.
- `aura-message` — *default `"caught in 4k"`, hidden until enabled*  
  The message the aura sends.
- `aura-range` — *default `6`, hidden until enabled*  
  How far the message-aura reaches (blocks).

**Tp macro**

- `tp-macro` — *default `false`*  
  Send /tpa or /tpahere to one player on a timer, waiting out the server's command cooldown and clicking through the DonutSMP confirm menu.
- `tp-macro-command` — *default `TmCommand.tpa`, hidden until enabled*  
  Send /tpa (you go to them) or /tpahere (they come to you).
- `tp-macro-player` — *default `""`, hidden until enabled*  
  Name of the player to send requests to.
- `tp-macro-interval` — *default `1`, hidden until enabled*  
  Seconds between requests.


### fake-visuals++

Client-side fakes for screenshots — a pay receipt that never sends, a sidebar of your own invention, fake stats and anyone's skin.

**Fake Pay**

- `fake-pay` — *default `false`*  
  Catch your own pay command before it is sent and print a receipt that looks real. Nothing reaches the server, so no money moves and the other person sees nothing at all.
- `command` — *default `"pay"`, hidden until enabled*  
  The command to catch, without the slash.
- `currency` — *default `"$"`, hidden until enabled*  
  Symbol to put in front of the amount.
- `block-command` — *default `true`, hidden until enabled*  
  Stop the command from being sent at all. Turning this off sends it for real, which defeats the point.

**Fake Sidebar**

- `sidebar` — *default `false`*  
  Draw a sidebar of your own with whatever numbers you like. It is painted by this addon, so the server has no idea it is there.
- `title` — *default `"Stats"`, hidden until enabled*  
  Heading at the top of the sidebar.
- `lines` — *default `"Balance: $1,204,000", "Kills: 1337", "Deaths: 0", "Playtime: 412h"`, hidden until enabled*  
  Each entry is one row. Write them however you like, e.g. "Balance: $1,204,000".
- `x` — *default `1400`, hidden until enabled*  
  Distance from the left of the screen.
- `y` — *default `120`, hidden until enabled*  
  Distance from the top of the screen.
- `background` — *default `rgba(0, 0, 0, 140)`, hidden until enabled*  
  Colour behind the sidebar.
- `text-color` — *default `rgba(255, 255, 255, 255)`, hidden until enabled*  
  Colour of the rows.

**Fake stats**

- `fake-stats` — *default `false`*  
  On your screen only, show your own name and stats on the server's real sidebar and tab list instead of a separate panel. Blank stats get scrambled numbers.
- `fake-name` — *default `"Shama"`, hidden until enabled*  
  Name to show for you on the sidebar and tab list. Blank keeps your own.
- `fake-money` — *default `"Shama"`, hidden until enabled*  
  Money to show, e.g. 1.2B. Blank scrambles it.
- `fake-shards` — *default `"Shama"`, hidden until enabled*  
  Shards to show. Blank scrambles it.
- `fake-kills` — *default `"Shama"`, hidden until enabled*  
  Kills to show. Blank scrambles it.
- `fake-deaths` — *default `"Shama"`, hidden until enabled*  
  Deaths to show. Blank scrambles it.
- `fake-playtime` — *default `"Shama"`, hidden until enabled*  
  Playtime to show. Blank scrambles it.
- `fake-team` — *default `"Shama"`, hidden until enabled*  
  Team to show. Blank scrambles it.

**Skin change**

- `skin-change` — *default `false`*  
  Wear any player's skin on your own screen: one name for yourself (including your first-person arm) and one for everyone else. Skins are fetched from Mojang by name; nobody else sees the change.
- `skin-self-player` — *default `""`, hidden until enabled*  
  Player whose skin you wear. Blank keeps your own.
- `skin-others-player` — *default `""`, hidden until enabled*  
  Player whose skin everyone else wears on your screen. Blank keeps theirs.


### force-commands++

Give yourself operator permissions so all commands work even with cheats off. Works where you have that authority (your own worlds and servers that allow it).

*No settings.*

### hide-chat++

Hides chat & history but still lets you type, and can hide your items on screen for streams.

**Modes** — Chat, Items, Chat_And_Items

**Modes** — Totem, Random, Empty

**General**

- `hide` — *default `Hide.Chat`*  
  What to hide. Chat hides the chat feed and history (you can still type). Items is no inv leak: your hotbar, inventory, armour model and held-item name show stand-ins instead of your real items, for streams and screen shares.

**No inv leak**

- `item-style` — *default `ItemStyle.Totem`, hidden until enabled*  
  What your items look like: Totem shows a totem in every slot, Random shows a believable made-up loadout, Empty shows nothing.
- `fill-empty-slots` — *default `true`, hidden until enabled*  
  Put stand-ins in empty slots too, so nobody can tell how full your inventory is.
- `hide-tooltips` — *default `true`, hidden until enabled*  
  Hide the tooltip of your own items in menus.
- `hide-item-name` — *default `true`, hidden until enabled*  
  Hide the item name that pops up above the hotbar when you switch slots.
- `hide-selected-slot` — *default `true`, hidden until enabled*  
  Hide the hotbar highlight, so nobody can tell which slot you hold.


### hostile-esp++

ESP for hostile mobs with an optional tracer.

**Modes** — Off, Outline, Fill, Both

**Modes** — Box, Wireframe

**General**

- `infinite-range` — *default `false`*  
  Ignore the range limit and show every loaded hostile mob. Note: the client only knows about entities the server has sent, so this reaches as far as your entity render distance, not literally infinite.
- `range` — *default `128`, hidden until enabled*  
  Only show mobs within this distance.

**Render**

- `mode` — *default `Mode.Box`*  
  How the mobs are rendered.
- `shape-mode` — *default `ShapeMode.Both`*  
  How the shapes are rendered.
- `fill-color` — *default `rgba(255, 0, 0, 30)`, hidden until enabled*  
  The fill/side color.
- `health-color` — *default `HealthColor.Off`*  
  Tint by health (green at full, fading to red). Choose whether it colors the Outline, the Fill, or Both. Off uses the fixed colors below.
- `line-color` — *default `rgba(255, 0, 0, 255)`*  
  The outline color (when health-color isn't tinting the outline).

**Tracers**

- `tracers` — *default `true`*  
  Draw a line from your camera to each hostile mob.
- `tracer-color` — *default `rgba(255, 0, 0, 200)`, hidden until enabled*  
  Color of the tracer lines.


### item-highlight++

Highlights dropped items on the ground.

**General**

- `color-by-rarity` — *default `true`*  
  Colour each item by how rare it is instead of using one flat colour: white common, yellow uncommon, pink rare, purple epic. Enchanted items get the rare colour too.
- `line-color` — *default `rgba(255, 255, 0, 220)`, hidden until enabled*  
  Colour of the box outline when rarity colouring is off.
- `fill-color` — *default `rgba(255, 255, 0, 40)`, hidden until enabled*  
  Colour of the box sides when rarity colouring is off.
- `common-color` — *default `rgba(220, 220, 220, 220)`, hidden until enabled*  
  Colour for ordinary items.
- `uncommon-color` — *default `rgba(255, 255, 85, 220)`, hidden until enabled*  
  Colour for uncommon items.
- `rare-color` — *default `rgba(255, 105, 180, 220)`, hidden until enabled*  
  Colour for rare and enchanted items.
- `epic-color` — *default `rgba(180, 80, 255, 220)`, hidden until enabled*  
  Colour for epic items.
- `fill-alpha` — *default `40`, hidden until enabled*  
  How solid the filled sides are when colouring by rarity.
- `tracers` — *default `false`*  
  Draw a line from you to each highlighted thing.
- `shape-mode` — *default `ShapeMode.Both`*  
  How boxes are drawn: outline only, filled sides only, or both.


### lag-detector++

Finds places the server is struggling — a farm, a stash full of hoppers, or anything else eating server time. Watches server tick rate, your own framerate, and how bad the worst frames get.

**General**

- `tps-threshold` — *default `15.0`*  
  Alert when estimated server TPS drops below this.
- `trigger-seconds` — *default `5`*  
  How many seconds TPS must stay low before alerting.
- `re-alert-cooldown` — *default `200`*  
  Minimum seconds between repeat alerts.
- `popup` — *default `true`*  
  Show an on-screen title popup.
- `chat` — *default `true`*  
  Send a chat message.
- `sound` — *default `true`*  
  Play an alert sound.
- `server-tps` — *default `true`*  
  Watch how fast the server is ticking. A sustained drop is the clearest sign something nearby is working it hard — usually a farm.
- `your-fps` — *default `false`*  
  Watch your own framerate as well. Some farms flood you with entities and particles rather than costing the server much, so your frames tank while the tick rate looks fine.
- `fps-below` — *default `40`, hidden until enabled*  
  Framerate that counts as struggling. Compare it against what you normally get, not a fixed idea of good.
- `worst-frames` — *default `false`*  
  Watch the worst one percent of frames rather than the average. Entity-heavy farms cause hitching that a steady average hides completely — this is what catches those.
- `worst-frames-below` — *default `50`, hidden until enabled*  
  How far below your normal framerate the worst frames must fall, as a percent. 50 means a stutter down to half your usual rate counts.
- `check-anywhere` — *default `true`*  
  Keep checking wherever you are, not just while chunks are streaming in. Leave this on if you want to find farms by standing near them rather than only noticing lag as you fly past.
- `settle-time` — *default `1.0`*  
  Extra wait after the last chunk lands, on top of the loaded check above. The client keeps building chunk meshes for a moment after the data arrives, and that costs frames — this rides it out so the counter starts on a settled world.
- `chunk-delay` — *default `0.0`*  
  Hold chunks you are flying towards for this long before letting them load. Flying forward loads the next chunks constantly, and every arrival restarts the settle timer, so a reading never lasts long enough to report. Delaying them lets the timer run out first, then they all load at once. 0 lets everything through immediately.
- `ready-radius` — *default `3`*  
  How many chunks around you must be loaded before readings count. This is what tells the module the world has actually finished arriving, rather than assuming a fixed loading time.
- `min-duration` — *default `8`*  
  How long the problem has to last before it's reported. Short spikes happen constantly and mean nothing; something sustained means something is actually there.
- `ignore-client-lag` — *default `true`*  
  Throw away TPS samples taken while your own game was stuttering. Without this, your own framerate dips look exactly like server lag and cause false alerts.
- `smoothing` — *default `0.3`*  
  How heavily to average the TPS estimate. Higher is steadier but slower to react; low values react fast but flicker.

**Already Loaded**

- `already-loaded` — *default `false`*  
  Flag areas the server already had in memory before you got there. A chunk it has to read from disk or generate takes real time to send; one somebody is keeping alive comes back almost instantly. A burst of instant arrivals means a chunk loader, a farm, or someone living there — and it works even when nothing is visible.
- `instant-threshold` — *default `3`, hidden until enabled*  
  A chunk arriving within this many milliseconds of the one before it counts as already loaded. Lower is stricter.
- `instant-run` — *default `24`, hidden until enabled*  
  How many instant arrivals in a row before it's reported. A couple happen naturally; a long run does not.

**Region Highlight**

- `highlight-region` — *default `true`*  
  While TPS is low, box the 32x32 chunk region you're standing in (the lagging region).
- `box-after-seconds` — *default `10`, hidden until enabled*  
  Only draw the region box once TPS has stayed low for this long. Stops the box flashing on brief dips.
- `region-size` — *default `32`*  
  Region size in chunks (Folia default here is 32).


### notifiers++

Rain + low-durability chat alerts, and a low health warning on the screen edges.

**Modes** — Heartbeat, Breath, Steady

**Modes** — Theme, Manual

**General**

- `rain` — *default `true`*  
  Notify when it starts raining.
- `rain-toast` — *default `false`*  
  Also show an advancement-style toast when it starts raining, once the weather has held for a second.
- `rain-toast-sound` — *default `true`, hidden until enabled*  
  Play the challenge sound with the rain toast.
- `low-durability` — *default `true`*  
  Warn when a tool is nearly broken.
- `durability-threshold` — *default `20`, hidden until enabled*  
  Warn once durability drops below this.

**Low health warning**

- `low-health-warning` — *default `false`*  
  Flashes the screen edges when your health is low.
- `warn-below` — *default `7`, hidden until enabled*  
  Start warning below this much health (2 = one heart).
- `count-absorption` — *default `true`, hidden until enabled*  
  Count golden-apple absorption hearts as health.
- `pulse` — *default `Pulse.Heartbeat`, hidden until enabled*  
  How the glow beats: a double heartbeat, a slow breath, or steady.
- `intensity` — *default `0.7`, hidden until enabled*  
  How strong the glow is.
- `reach` — *default `0.16`, hidden until enabled*  
  How far in from the edges the glow reaches, as a share of the screen.
- `edge-line` — *default `true`, hidden until enabled*  
  Draw a thin bright line along the screen edge as well.
- `color` — *default `GlowColor.Theme`, hidden until enabled*  
  Theme uses Meteor's accent colour; Manual uses the colours below.
- `glow-color` — *default `rgba(0x34, 0x78, 0xF6)`, hidden until enabled*  
  Colour of the edge glow.
- `edge-color` — *default `rgba(0xA9, 0xC8, 0xFF)`, hidden until enabled*  
  Colour of the edge line.


### order-ah-trader++

DonutSMP: sells an item on the auction house, undercuts other sellers, relists when beaten and restocks itself through /order buy orders. Can run auto sell or order dropper instead.

**Modes** — Beat_Top_Order, Fixed

**Modes** — Trader, Auto_Sell, Order_Dropper

**General**

- `macro` — *default `Macro.Trader`*  
  What to run. Trader is the auction house trader set up below; Auto Sell keeps the /sell menu open and sells everything not on its never-sell list; Order Dropper collects one of your orders and drops pages of it, then turns off. The product, selling and restock settings only apply to Trader.
- `product` — *default `1`*  
  Which of the five product slots to trade. Each slot keeps its own item and prices.

**Auto sell**

- `never-sell` — *default `"minecraft:netherite_sword", "golden_apple", "minecraft:totem_of_undying"`, hidden until enabled*  
  Items that are never put in the /sell menu, as item ids (minecraft: is optional).

**Order dropper**

- `drop-order-slot` — *default `0`, hidden until enabled*  
  Which of your orders to drop from, counting from 0 for the first one in Your Orders.
- `drop-pages` — *default `1`, hidden until enabled*  
  How many pages of the collect menu to drop.
- `drop-delay` — *default `0.5`, hidden until enabled*  
  Seconds to wait between dropping pages.


### packet-logger++

Lists the network packets going past in chat — a debug tool for seeing what the server is actually sending.

**General**

- `incoming` — *default `true`*  
  Log packets coming from the server.
- `outgoing` — *default `false`*  
  Log packets you send.
- `name-filter` — *default `""`*  
  Only log packets whose class name contains this (blank = all).


### performance++

Keeps Shama's background scanners inside a small time budget each tick so they don't drop frames, with an FPS readout. Turn it off to compare.

**General**

- `optimize-client` — *default `true`*  
  Hold the scanners to the time budget below. Off lets them run as fast as they like.
- `show-stats` — *default `true`*  
  Show FPS and how long the scans took last tick in the bottom-right corner.
- `frustum-culling` — *default `true`*  
  Skip drawing scanner boxes that are off screen.
- `scan-budget-ms` — *default `2.0`*  
  How many milliseconds per tick the scanners may use together.


### ping-spoofer++

Raises your measured ping by delaying KeepAlive packets, or delays all packets for fake lag.

**Modes** — Dynamic, Always

**General**

- `fake-lag (risky)` — *default `false`*  
  Lag EVERYTHING — every packet in both directions is held, not just KeepAlive. This is full blink-style desync: the world freezes and your actions land in a burst when it releases. Off = only spoof the ping number.
- `delay` — *default `250`*  
  Baseline hold time (ms). Realistic fluctuation moves around this value. Keep well under ~15s or the server may time you out.
- `realistic-fluctuation` — *default `true`*  
  Make the spoofed ping wander like a real connection instead of sitting on a flat number.
- `min-percent` — *default `80`, hidden until enabled*  
  Lowest the delay may drift to, as a percent of the baseline.
- `max-percent` — *default `120`, hidden until enabled*  
  Highest the delay may drift to, as a percent of the baseline.
- `change-per-tick` — *default `20`, hidden until enabled*  
  How far the delay can randomly move each tick, as a percent of the min-max range. Lower = smoother drift.

**Ticks**

- `delay-outgoing (risky)` — *default `false`*  
  Hold packets you send. This is what actually raises your measured ping.
- `outgoing-ticks` — *default `5`, hidden until enabled*  
  How many ticks to hold outgoing packets (20 ticks = 1 second). Used instead of the ms delay when ticks are on.
- `delay-inbound (risky)` — *default `false`*  
  Also hold packets you receive, so the world updates late too. Makes the lag look symmetrical rather than one-sided.
- `inbound-ticks` — *default `5`, hidden until enabled*  
  How many ticks to hold incoming packets before applying them.
- `use-ticks` — *default `true`*  
  Use the tick counts above instead of the millisecond delay below.

**Combat fake lag**

- `combat-fake-lag (risky)` — *default `false`*  
  Hold only your movement packets for a short delay so the server sees you a little behind. Dynamic lags only while you walk at a player you aim at; any hit, click or chat sends what was held first. Leaves the ping spoofing above alone.
- `lag-mode` — *default `ClMode.Dynamic`, hidden until enabled*  
  Dynamic lags only while you walk toward a player you are aiming at; Always lags all the time.
- `lag-delay` — *default `100`, hidden until enabled*  
  How long to hold movement packets, in milliseconds.
- `lag-range` — *default `6`, hidden until enabled*  
  How close the player you aim at must be for Dynamic to lag.
- `show-server-position` — *default `true`, hidden until enabled*  
  Draw a box where the server thinks you are while packets are held.


### swarm++

Coordinate your own alt accounts (host/worker) over a port you control.

**Modes** — Host, Worker

**General**

- `mode` — *default `Mode.Worker`*  
  Which mode to use.
- `host-ip` — *default `"127.0.0.1"`, hidden until enabled*  
  Worker: host to connect to.
- `port` — *default `25566`*  
  Network port to use.


### time-changer++

Force a custom client-side time of day.

**General**

- `time` — *default `6000`*  
  Time of day to force (0 = dawn, 6000 = noon, 18000 = midnight).


### trail++

A fading trail behind you.

**General**

- `length` — *default `80`*  
  How many points to keep.
- `color` — *default `rgba(120, 200, 255, 200)`*  
  Highlight colour.
- `fade` — *default `true`*  
  Fade the tail out.

