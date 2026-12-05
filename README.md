<h1 align="center">Shama Addon</h1>

<p align="center">
  <a href="https://github.com/Eabusham2/Shama-Addon/actions/workflows/build.yml"><img src="https://github.com/Eabusham2/Shama-Addon/actions/workflows/build.yml/badge.svg" alt="Build"></a>
  <a href="https://github.com/Eabusham2/Shama-Addon/releases/latest"><img src="https://img.shields.io/badge/download-latest%20build-blue" alt="Download the latest build"></a>
  <img src="https://img.shields.io/badge/Minecraft-1.21.11-brightgreen" alt="Minecraft 1.21.11">
  <img src="https://img.shields.io/badge/loader-Fabric-blue" alt="Fabric">
  <img src="https://img.shields.io/badge/licence-GPL--3.0-orange" alt="GPL-3.0">
</p>

<p align="center">
  <b>104 modules for Meteor Client</b>, built around finding what other people have hidden —<br>
  bases, stashes, farms and players — with a full set of combat, movement and utility modules alongside.
</p>

<p align="center">
  Modules I made for my own use. Putting it up in case it's useful to someone else. Built off the Meteor addon template.<br>
  <b>Use at your own risk.</b>
</p>

---

## Download

**[⬇ Get the latest build](https://github.com/Eabusham2/Shama-Addon/releases/latest)**

Every push to `main` runs the checks, builds the jar, and replaces the release tagged
`latest` — so that link never changes and always points at the newest build. Nothing is
published unless the build passes, so a broken commit cannot become a download.

1. Install [Fabric](https://fabricmc.net/) for Minecraft 1.21.11 and [Meteor Client](https://meteorclient.com/)
2. Drop the `.jar` into your `mods` folder next to Meteor
3. Launch — the modules appear in the Meteor menu under their own categories

---

## What's in it

| Category | Modules | What it covers |
|---|---:|---|
| [Finding bases, stashes & players](#finding-bases-stashes--players) | 35 | Bases, stashes, farms and players — found from chunk data, packets, sounds, block patterns and timing. |
| [Combat](#combat) | 15 | Crystals, bows, auras and self-defence. |
| [Movement](#movement) | 15 | Flight, elytra, freecam, Baritone travel, following a teammate and movement helpers. |
| [Player](#player) | 18 | Mining, inventory and interaction with the world. |
| [Misc](#misc) | 21 | Rendering, chat, HUD, timing and utilities. |
| **Total** | **104** | |

Every module has settings, and every setting explains itself when you hover over it in-game.
➡ **[MODULES.md](MODULES.md)** is the full write-up: all 104 modules, every setting, its
default, and every mode.

### What "(risky)" means

A handful of settings are named **(risky)**. Those fabricate movement, rotation, timing or a
position you did not actually have — telling the server something untrue about yourself. They
reach further than the safe options and they are the only things here an anti-cheat has reason
to object to, so a rubber-band or a kick is possible. Every one is **off by default**, and in
some modules they sit behind a second switch as well. Anything without the tag only ever reads
what the server already sent you.

---

## Worth starting with

- **anti-anti-esp++** — Recovers blocks the server left out of your chunk data. It listens to the messages that carry a real position — block entities, particles, sounds, live block changes — and keeps only the ones landing where your client shows plain stone, which is the server contradicting itself. Leak ESP boxes every block entity the server lets slip, and blocks it hides but still gives away through chest and crafter events, sounds and light. Storage ESP bypass boxes chests, shulkers, spawners and other storage found from block states as well as block entities, so storage the server strips the block entity from still shows.
- **active-chunk-detector++** — Tells a chunk somebody is holding open from one nobody has touched, by reading the parts of its state that only move while a player is near.
- **anomaly-scan++** — Learns what ordinary ground looks like on your server, then flags what does not match. Finds builds made from plain terrain that block lists never catch.
- **find-log++** — Every find from every detection module in one list with coordinates, sorted by distance or by when it happened.
- **search-map++** — Remembers the ground you have already swept and points you at what you have not.

---

## All modules

### Finding bases, stashes & players

*Bases, stashes, farms and players — found from chunk data, packets, sounds, block patterns and timing.*

<details>
<summary><b>35 modules</b> — click to expand</summary>

- **active-chunk-detector++** — Tells a chunk somebody is holding open from one nobody has touched, by reading the parts of its state that only move while a player is near it.
- **anomaly-scan++** — Learns what ordinary ground looks like on this server, then flags the chunks that do not match — finds builds made from plain terrain that block lists never catch.
- **anti-anti-esp++** — Recovers blocks the server left out of your chunk data. It listens to the messages that carry a real position — block entities, particles, sounds, live block changes — and keeps only the ones landing where your client shows plain stone, which is the server contradicting itself. Also has leak ESP and a storage ESP bypass.
- **base-detector++** — Flags chunks emitting heavy particle activity (working bases).
- **block-entity-debug++** — Finds chests, hoppers, spawners and other containers below a set height — a stash finder.
- **break-indicators++** — Boxes blocks being broken, shrinking with progress.
- **chunk-finder++** — Base/stash chunk finder with selectable detection methods (geology, entities, growth, velocity). Also has the old client's chunk scanner (marks patched shafts and out-of-place stacks, and with the world seed rebuilds what each chunk should look like and marks what differs), alongside or instead of its own methods.
- **chunk-loader++** — Keeps the server sending you chunks instead of letting them settle. Safe methods ask politely; the risky ones claim a position you aren't at and load far more ground.
- **deep-activity++** — Everything block-update based, each its own tick: hidden chunk activity below a Y line, raw update positions anywhere, and mining-rate / tunnel alerts.
- **find-log++** — Collects every find from every detection module into one list with coordinates, sorted by distance or by when it happened.
- **geode-finder++** — Marks amethyst so you can tell a farmed geode from an untouched one — colour each crystal by how grown it is, or box the whole geode. Amethyst bypass finds geodes anti-xray hides, from the blocks and the light the server still sends.
- **hidden-player-detect++** — Spots players moving around underground where you can't see them, by picking up the traces their movement leaves behind. Player bypass reads light and chunk signals for players hidden from you, with an optional auto-RTP sweep, and anti vanish catches vanished players from the tab list.
- **hole-finder++** — Finds shafts someone dug and then plugged behind them, and marks the exact block that caps each one. Hole ESP boxes 1x1 and 3x1 shafts, dug tunnels and staircases in the chunks around you.
- **hopper-debug++** — Finds hoppers and reads the signal strength around them, which gives away sorting systems and hidden storage.
- **light-debug++** — Everything to do with light in one place: lit blocks and light sources, where mobs can spawn, a base finder (dark-chunks) that flags chunks with any block light deep underground — a lit, carved-out space where the ground should be pitch black — and underground light, which boxes artificially lit blocks below ground, brighter for stronger light.
- **loaded-region-finder++** — Finds 512x512 regions that have an unusual number of chunks loaded — chunk loaders, big bases and other places the server is working hard.
- **logout-spots++** — Marks where other players log out.
- **ocean-monument-finder++** — Detects nearby ocean monuments by spotting guardian entities (their only habitat).
- **ore-sim++** — Predicts where ores are from the world seed, accurate to vanilla generation. Enter a seed or let it detect one.
- **ore-spotter++** — X-ray that highlights ores through terrain, kept smooth so it doesn't stutter as you move. Also has the old client's netherite finder: in the Nether it boxes the chunk sections where the chunk data shows hidden ancient debris, with tracers, and can probe them block by block (risky).
- **particle-esp++** — Highlights particles spawning underground while you're above ground (someone is down there).
- **player-detector++** — Popup / sound / chat when another player renders near you, plus detection actions: switch modules, panic pay, a Discord webhook or a disconnect the moment anyone appears in your world.
- **rare-finder++** — Highlights genuinely rare things — on the ground, in item frames, or placed as blocks — and can beam them so you spot them from far off.
- **region-map++** — Shows the server's region grid - every region numbered and shaded by which datacentre it runs on, with a marker for the one you're in.
- **rtp-finder++** — Teleports around with /rtp hunting for rare loot, marks anything it finds with a beacon, and stops itself once it does.
- **search-map++** — Remembers which ground you have already swept and points you at the ground you have not, so you stop covering the same area twice.
- **signal-scanner++** — Hunts for the redstone and wiring signatures that give away hidden bases and farms.
- **sound-detector++** — Marks where sounds come from — chests, furnaces, pistons, villagers, players, totems, mining and whatever else you pick — with a box and a full-height column, so bases and hidden players give themselves away. You choose the blocks, entities and items to listen for; range is in chunks (4 by default), at every height.
- **spawn-cluster-finder++** — Boxes chunks with unusually dense live hostile-mob counts.
- **spawner-finder++** — Highlights mob and trial spawners through terrain, at any height.
- **staff-detector++** — Alerts (popup/chat/sound) when likely staff go online or offline, a DonutSMP staff list panel with an alarm, and a chat line with a watch link when DonutSMP staff go live on YouTube or TikTok. Also has the media base finder: after /rtp it tells you which DonutSMP media are on the goliath you land on.
- **stronghold-finder++** — Works out where the stronghold is from two ender eye throws and marks the spot.
- **sus-chunk-finder++** — Finds chunks where plants and blocks have overgrown far past natural amounts — a sign someone has been living or AFKing nearby keeping the area loaded. Not a farm finder. Also runs the old client's sus chunk finder and better sus chunk, alongside its own finder or instead of it.
- **tunnel-finder++** — Finds long straight tunnels players have dug, including ones far underground you'd never stumble across.
- **voice-chat-sniffer++** — Highlights the chunk of a deep voice-chat transmitter (passive, no audio).

</details>

### Combat

*Crystals, bows, auras and self-defence.*

<details>
<summary><b>15 modules</b> — click to expand</summary>

- **attribute-swap++** — Swaps slots on attack to refresh weapon attributes/cooldown, and spear swap: a key that switches to your spear for a lunge or a reach poke and then back. Also a shield breaker (swaps to an axe for hits into a raised shield; the PvP bots use it too) and a mace swap with a smash assist.
- **auto-city++** — Breaks the block beside a target in a hole to expose them. The Precise engine mines it with server-side rotations and checks the server saw each step.
- **auto-log++** — Auto-disconnect at low health or when a player approaches.
- **bombaura++** — Auto anchor/bed aura (place, charge, detonate on nearby enemies). The Precise engine guards the blast with glowstone and keeps off a killed player's loot.
- **bow-aimbot++** — Auto-aims your bow at the nearest target while drawing.
- **combat-extras++** — Small combat helpers, each with its own switch: bow-spam, auto-exp, fast XP (throws XP bottles faster while you hold use) and d-tap; W-tap (resets your sprint after a sprint hit); friend guard (holds back any hit or spear stab on a friend); hover totem (with a container open, the totem under your cursor goes to your offhand); jump reset (jumps the tick knockback lands); and knockback delay (risky; takes some hits' knockback a random moment late). Also a triggerbot: hits the enemy under your crosshair once your swing is charged. And aim assist: while you move the mouse, eases your crosshair onto the nearest enemy player.
- **combat-macros++** — Anchor / wind-pearl combo macros on a keybind, plus a right-click anchor macro, a right-click crystal macro and a key that throws a pearl or a wind charge and swaps back.
- **crystal-aura++** — Places and blows end crystals for you. Also carries the helpers: crystals you hit vanish on your client straight away so you can chain into the next one, and the best spot to place is highlighted. Turn place and break off to use it as helpers only. The Precise engine scores every placement by damage and waits for the server to confirm each crystal.
- **crystal-optim++** — Makes crystals you hit vanish on your client straight away so you can chain into the next one, and highlights the best spot to place. Smart removal removes only the crystal your hit really breaks and puts it back if the server keeps it.
- **fast-bow++** — Draw bows and crossbows much faster than normal.
- **godmode++** — Makes you effectively unkillable — negates fall damage, knockback and other harm. How much applies depends on the server. DonutSMP no fall rewrites your movement packets after a long fall so DonutSMP never counts it.
- **hit-particles++** — Spawns particles on the entity you attack. Impact bursts aim them out from where the hit landed, with more particle types; glyph particles draw ankh, scarab, sand and spark glyphs for totem pops, projectile trails and your footsteps.
- **pvp-bot++** — Fights the nearest enemy player on its own: with a sword or axe (keeping out of their reach while charging, timing crits, strafing, eating golden apples), or with crystals and anchors (steering the crystal, anchor and city modules, guarding, eating, mending, refilling and pearling). A third mode sends /tpahere to online players one at a time and fights whoever arrives (servers can detect this).
- **self-defense++** — Self web / trap / anvil in one module.
- **wallbang++** — Lets you attack targets through walls. Whether it lands depends on the server.

</details>

### Movement

*Flight, elytra, freecam, Baritone travel, following a teammate and movement helpers.*

<details>
<summary><b>15 modules</b> — click to expand</summary>

- **auto-wasp++** — Auto-fly pursuit that holds an offset over the nearest target.
- **click-tp++** — Blink forward along your look. Bind a key and tap it. Right-click teleport (risky) instead keeps it on and teleports you onto any block you right-click, up to 210 blocks away.
- **elytra-fly++** — Enhanced elytra flight with extra control and boost options.
- **fast-climb++** — Climb ladders/vines faster.
- **flight++** — Fly freely. How well it holds up depends on the server's anti-cheat.
- **freecam++** — Smooth free-flying detached camera with pathing / rotate / sneak options, and follow chunks, which moves the client's chunk centre with the camera so terrain keeps showing far from your body.
- **jumps++** — High / long / air / auto jump in one module, and no jump delay.
- **mirror++** — Copies another player's movement so a teammate can take you somewhere while you're away: walks the path they walked, jumps, sneaks, looks and flies with them, opening your elytra, firing a rocket and throwing a pearl only where they did, and gets on and off boats, minecarts, horses, camels, pigs, striders and happy ghasts when they do — in their seat if there's a free one, otherwise a free one nearby or your own boat or minecart, picked back up if they pick up theirs. `.mirror <player>` stays with them; `.shadow <player> [seconds]` follows the same path a set time behind; Baritone walks you back to them when you fall too far behind, without breaking or placing anything. Press a movement key to take over; `.mirror stop` ends it.
- **movement-extras++** — GUI-move / entity-control / slippy / reverse-step in one module, plus air stuck (risky; freezes you in place, even mid-air, on a key of your choice) and anti trap (removes the armor stands and chest minecarts used to box players in). Also boat fly and entity speed, each with two engines: the old client's and Meteor's own from before Meteor folded them into its Entity Control.
- **noclip++** — Lets you move freely through blocks. Works where the server doesn't correct your position (own worlds and lenient servers). Boat noclip (risky) flies the boat you ride through blocks on servers, pacing its moves to what the server accepts.
- **reverse-step++** — Fall down small ledges instantly.
- **snap-tap++** — When you hold two opposite movement keys at once, the most recently pressed one wins instead of both cancelling out.
- **speed++** — Move faster than normal. How much you can get away with depends on the server's anti-cheat.
- **travel++** — Baritone takes you to a position — straight there, or through the Nether along the highways, mining through or digging the highway out as it goes. Start a trip with `.travel <x> <z>` (or `<x> <y> <z>`, optionally followed by `nether` or `overworld`); `.travel stop` ends it. Or fly there with the elytra autopilot: it rockets up, glides, lands at the target, and repairs with XP, eats and buys rockets and XP bottles from /ah on the way.
- **trident-boost++** — Riptide-launch in any conditions with a trident, or trident util: the real riptide out of water, with a shorter charge.

</details>

### Player

*Mining, inventory and interaction with the world.*

<details>
<summary><b>18 modules</b> — click to expand</summary>

- **auto-sign++** — Copies your first sign's text onto every sign after.
- **autoer++** — Auto-tool + auto-mount (and more) in one module, with a legit auto tool that only switches hotbar slots like a player and knows DonutSMP shard pickaxes and drills.
- **chunk-reloader++** — Runs a command sequence (delhome -> sethome -> rtp -> home) to force a chunk reload, or relogs once each time you go below a height in the overworld.
- **home-utils++** — Save/goto named coordinate homes; optional auto-walk, and a coord snapper key that copies the coordinates you look at (or stand on) and can post them to a Discord webhook.
- **instant-mine++** — Break blocks far faster, with several methods to choose from (speed multiplier, packets, abort, sequenced, or an area nuker). Strength depends on the server.
- **invisibility++** — Turns you invisible to other players and mobs. How complete the invisibility is depends on the server.
- **miner++** — Mines for you — vein mining, fast packet mining, or a wide excavator, all in one module. Also anti ghost block (broken blocks wait for the server's answer) and an area miner that clears everything between two corners, walking and turning by hand.
- **nbt-adder++** — Copy item NBT by middle-click and apply custom NBT/components to held items (creative). Java component-system equivalent of Horion's NBT editor.
- **no-break-delay++** — Removes the cooldown between breaking blocks. Mine continuously with no pause.
- **no-cooldown++** — Removes the attack-swing delay and item cooldowns (like ender pearls) so you can act back-to-back. Strength depends on the server.
- **portal-inv++** — Access your inventory during portal transit loading.
- **reach++** — Extends attack range with selectable targeting. Rejected by strict server anti-cheats.
- **render-method++** — Forces chunks to reload so terrain the server sent but your client never drew shows up.
- **schematic-builder++** — Builds a litematica schematic through the ordinary placement path — real rotations eased into rather than snapped to, real faces, scaffolding instead of blocks floating on nothing, and a pace that wanders and tires. Can let Baritone do the walking while every block still goes down by hand. Its engine setting also runs the old client's schematic builder (builds the active Litematica placement layer by layer, buying blocks on the auction house) or its easy place printer. Both need Litematica: without it they show as needing Litematica and cannot be picked.
- **swing-speed++** — Controls how fast your arm swings — a set speed, a fixed duration, or auto-timed to whatever you're doing (mining a block, attacking, or using any item like fireworks). It can also show your 3D arm holding the item, turn your sword into a CS-style knife (butterfly, karambit or katana) with inspect animations on a key, and swap the swing for a slash, chop, hook, spin, double tap or push.
- **timer++** — Speeds up or slows down your game clock, with several styles and fine control.
- **world-extras++** — Flamethrower / liquid-fill world helpers.
- **y-level-spoof++** — RISKY: Tries to fake your height to the server without moving you. Most anti-cheats will catch this.

</details>

### Misc

*Rendering, chat, HUD, timing and utilities.*

<details>
<summary><b>21 modules</b> — click to expand</summary>

- **anti-afk++** — Periodic actions to prevent AFK kicks.
- **bang++** — Hover behind or in front of a player and swing to touch them. Normal mode locks on; Legit mode walks there first with Baritone.
- **block-overlay++** — A smooth, animated outline and fill on the block you look at, in place of the vanilla outline: glides between blocks, fills as you mine, flows through colours.
- **book-bot++** — Writes the held writable book with your text.
- **bypass++** — Small client-side tweaks that make other modules look more legitimate to anti-cheats: smoothed and slightly noisy rotations, delays in command macros varied so they don't run like clockwork, and a translation guard — when a server makes your client fill in a sign or anvil name to fish for mod translation keys, Meteor's and Shama's own keys come back untranslated.
- **camera-tweaks++** — Custom FOV and view-bob overrides (the FOV can be applied while drawing, so it goes past 110 without touching your option), motion blur when you turn, and colour grading (vibrance, contrast, brightness, warmth and a vignette).
- **chat-extras++** — Chat spam + proximity message-aura, and a tp macro that sends /tpa or /tpahere to one player on a timer.
- **fake-visuals++** — Client-side fakes for screenshots — a pay receipt that never sends, a sidebar of your own invention, or your own name and stats on the server's real sidebar and tab list. Also skin change: wear any player's skin on your own screen, on yourself (first-person arm too) or on everyone else.
- **force-commands++** — Give yourself operator permissions so all commands work even with cheats off. Works where you have that authority (your own worlds and servers that allow it).
- **hide-chat++** — Hides chat & history but still lets you type, or hides your items on screen for streams (hotbar, inventory, armour model, held-item name), or both.
- **hostile-esp++** — ESP for hostile mobs with an optional tracer.
- **item-highlight++** — Highlights dropped items on the ground.
- **lag-detector++** — Finds places the server is struggling — a farm, a stash full of hoppers, or anything else eating server time. Watches server tick rate, your own framerate, and how bad the worst frames get.
- **notifiers++** — Rain + low-durability chat alerts, an advancement-style rain toast, and a low health warning: the screen edges glow in time with a heartbeat that speeds up as your health drops.
- **order-ah-trader++** — DonutSMP: sells an item on the auction house, undercuts other sellers, relists when beaten, collects sales and restocks itself through /order buy orders. Five product slots. Can run auto sell (keeps /sell going) or order dropper instead.
- **packet-logger++** — Lists the network packets going past in chat — a debug tool for seeing what the server is actually sending.
- **performance++** — Keeps Shama's background scanners inside a small time budget each tick so they don't drop frames, with an FPS readout. Turn it off to compare.
- **ping-spoofer++** — Raises your measured ping by delaying KeepAlive packets, or delays all packets for fake lag. Combat fake lag (risky) holds only your movement packets while you walk at a player you aim at.
- **swarm++** — Coordinate your own alt accounts (host/worker) over a port you control.
- **time-changer++** — Force a custom client-side time of day.
- **trail++** — A fading trail behind you.

</details>

### Bang module — `bang++`

A master module with two modes. **Command only works if `bang++` is enabled; enabling the module alone doesn't bang.**

**Normal** — Instant hover-lock behind (or in front of) the target. Body stays locked; you can look around (camera + head clamped to **±59°**). Your hips and legs swing forward together to touch their back, then draw away. No walking or crouching. Custom tilt visible on your client only. Settings: height, distance, speed, **front/back**, **Normal/Legit**. `height` min 0.

**Legit** — Baritone walks you to the target first, then you walk/crouch in and out with vanilla animation — looks like a real player doing it. Optional crouch at contact. Others see real movement. (Needs Baritone.)

**`.bang`** (command, `bang++` required):
- `.bang <player> [speed] [front|back]` — start; speed optional (default = `speed` setting); `front`/`back` optional (default = `position` setting); `front` turns you around to face target
- `.bang Alex 2` — example: target Alex at 2 swings/second
- `.bang <player>` while already banging that player — **unbangs them**
- `.bang` no-arg — stop banging (module stays on)
- `.unbang` — stop banging

**`.banganim`** (standalone, **no module**, no target lock):
- `.banganim [speed]` toggle — same Normal pose, **not locked**, you can move + turn; speed optional
- `.banganim noclip` — working noclip + **no player collision/pushing**
- `.unbanganim` — off (restores noClip)

Settings in GUI persist.

---

## Every module, one line

For searching the page with a single find:

`active-chunk-detector++, anomaly-scan++, anti-anti-esp++, base-detector++, block-entity-debug++, break-indicators++, chunk-finder++, chunk-loader++, deep-activity++, find-log++, geode-finder++, hidden-player-detect++, hole-finder++, hopper-debug++, light-debug++, loaded-region-finder++, logout-spots++, ocean-monument-finder++, ore-sim++, ore-spotter++, particle-esp++, player-detector++, rare-finder++, region-map++, rtp-finder++, search-map++, signal-scanner++, sound-detector++, spawn-cluster-finder++, spawner-finder++, staff-detector++, stronghold-finder++, sus-chunk-finder++, tunnel-finder++, voice-chat-sniffer++, attribute-swap++, auto-city++, auto-log++, bombaura++, bow-aimbot++, combat-extras++, combat-macros++, crystal-aura++, crystal-optim++, fast-bow++, godmode++, hit-particles++, pvp-bot++, self-defense++, wallbang++, auto-wasp++, click-tp++, elytra-fly++, fast-climb++, flight++, freecam++, jumps++, mirror++, movement-extras++, noclip++, reverse-step++, snap-tap++, speed++, travel++, trident-boost++, auto-sign++, autoer++, chunk-reloader++, home-utils++, instant-mine++, invisibility++, miner++, nbt-adder++, no-break-delay++, no-cooldown++, portal-inv++, reach++, render-method++, schematic-builder++, swing-speed++, timer++, world-extras++, y-level-spoof++, anti-afk++, bang++, block-overlay++, book-bot++, bypass++, camera-tweaks++, chat-extras++, fake-visuals++, force-commands++, hide-chat++, hostile-esp++, item-highlight++, lag-detector++, notifiers++, order-ah-trader++, packet-logger++, performance++, ping-spoofer++, swarm++, time-changer++, trail++`

---

## HUD elements

Four extra elements in Meteor's HUD editor, under the **Shama** group:

- **shama-radar** — top-down radar of nearby players, north-up, so you can see who is around
  without turning. Size, range, background and colours are adjustable.
- **shama-base-radar** — a radar for base hunting: players in red, mobs in yellow, 96 blocks
  out by default.
- **shama-light** — block and sky light where you stand.
- **shama-region** — the region file you are in (`r.X.Z`, 32×32 chunks), for stash hunting.

---

## Commands

- `.travel <x> <z> [nether|overworld]`, `.travel <x> <y> <z> [nether|overworld]`, `.travel stop`
  — a **travel++** trip.
- `.mirror <player>`, `.shadow <player> [seconds]`, `.mirror stop` — **mirror++**.
- `.bang`, `.unbang`, `.banganim`, `.unbanganim` — see [Bang module](#bang-module--bang) above.
- `.nbt [data]` — paste Java NBT, or leave it blank to use your clipboard (for example what
  **nbt-adder++** copied). An item (has `id`) goes into your hand in creative; a structure
  (`size` + `blocks`) is placed at your feet in a world you are hosting.
- `.bnbt [data]` — the same for Bedrock: a Horion or Toolbox kit or item string, or base64 of a
  `.mcstructure` file, converted to Java first. Shulker and chest kits arrive already filled.
  The conversion is best-effort.

---

## Log cleaner

Not a module: it runs by itself as the game starts, before other mods load, and decides what goes
into `.minecraft/logs/latest.log` and the console. It is on by default.

Each line is checked in this order:

1. **Force-hide list** — always removed, crash lines included. Covers Meteor and its addons,
   Baritone, seed crackers, known cheat clients, printers, and this addon.
2. **Crashes and errors** — kept, so a real crash still shows up (*Show crashes*).
3. **Mode** — **Denylist** (default) keeps everything else apart from a few extra terms
   (`xray`, `killaura`, `aimbot`, `autototem`, `autocrystal`). **Allowlist** keeps only lines that
   match a long list of everyday mods and vanilla startup messages, and hides the rest.

It also hides the loader's mod-list dump (*Hide mod list*) and harmless render and sign-in spam
from other mods (*Hide render spam*), and writes every line it keeps to a separate
`logs/shama-clean.log` (*Write clean log*). The loader writes a few lines before the filter
starts, such as the first "Loading N mods" summary, so those can still reach `latest.log`;
`shama-clean.log` never has them.

**Settings:** with [Mod Menu](https://modrinth.com/mod/modmenu) installed, the config button for
Shama addon opens the *Log Filter* screen: on/off, mode, and the toggles above. Changes apply on
the next launch. Everything, including the word lists and a regex option, is in
`config/shama-log.json`, which is written on first launch.

---

## Building it yourself

```bash
./gradlew build
```

You will need **Java 21**. The finished `.jar` lands in `build/libs/`.

**The same checks CI runs, before you push:**

```bash
python3 tools/check_sources.py
```

This is the precheck. It takes a couple of seconds, needs no Java, and gates the Gradle build
in CI — so a mistake it can catch fails in seconds rather than after a full build. It looks for
unbalanced braces and brackets, unused or duplicated imports, settings that are declared and
then never read, an `@EventHandler` that has drifted off its method, two settings in one module
sharing a name, anything used above the line that declares it, `.visible()` pointed at a
non-boolean, modules missing their `++` or a description, and a mixin listed in a required
config with no file behind it — that last one crashes the client at startup rather than failing
the build, which is why it is checked here.

It does not replace the compiler. It catches the layer underneath: things that compile but are
wrong, and things that break at runtime instead of at build time.

---

## If something goes wrong

**A build failed.** Open the [Actions tab](https://github.com/Eabusham2/Shama-Addon/actions) and
look at the newest run. `Precheck` failing means one of the checks above — the log names the file
and the problem. `Gradle build` failing is a real compile error, and the log gives the file, the
line and the symbol.

**Releases stopped appearing.** The workflow needs permission to publish. In
**Settings → Actions → General → Workflow permissions**, pick **Read and write permissions**.
Without it the build passes and then fails at the release step with a 403. Anyone forking this
has to do the same.

**A module misbehaves in game.** Open an
[issue](https://github.com/Eabusham2/Shama-Addon/issues/new) with the module name, what you
expected, and what happened. If the game crashed, the log in `.minecraft/logs/latest.log` is the
useful part.

---

## Licence

**GPL-3.0-or-later.** Meteor Client is GPL-3.0 and that licence is copyleft, so anything built
against it carries the same terms: use it, change it, share it, but keep it open. See [LICENSE](LICENSE).

Copyright (C) 2026 Eabusham2

---

## Credits

- The ping spoof in **ping-spoofer++** comes from the [Vector addon](https://github.com/cally72jhb/vector-addon).
- The Baritone mining hook is ported from Nora Tweaks.
- **ore-sim++** is ported from [Meteor Rejects](https://github.com/AntiCope/meteor-rejects) (GPL-3.0), which took it from [Atomic](https://gitlab.com/0x151/atomic).
- Built from the [Meteor addon template](https://github.com/MeteorDevelopment/meteor-addon-template).
- AI

## Search keywords (ignore)

`shama-addon`, `minecraft`, `minecraft-java`, `minecraft-1-21-11`, `fabric`, `fabric-mod`,
`meteor-client`, `meteor-addon`, `client-side`, `java`, `gradle`, `base-finder`,
`stash-finder`, `chunk-detection`, `block-entities`, `particle-esp`, `ore-highlighting`, `geode-finder`,
`stronghold-finder`, `tunnel-finder`, `redstone-detection`, `search-map`, `combat-modules`, `movement-modules`,
`elytra`, `freecam`, `inventory-tools`, `schematic-building`, `litematica`, `packet-logger`,
`lag-detection`, `hud`, `baritone`, `nether-travel`, `nether-highways`, `highway-mining`, `sound-esp`, `sound-detector`, `follow-player`, `mirror`, `shadow`, `afk-follow`, `vehicle-follow`, `log-cleaner`, `log-filter`, `log-spoofer`, `radar-hud`, `region-hud`, `nbt-command`, `bedrock-nbt`
