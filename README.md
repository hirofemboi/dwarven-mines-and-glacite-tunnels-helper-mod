# Mining Commission Tracker

A client-side Fabric mod for Hypixel SkyBlock's Dwarven Mines and Glacite Tunnels, for Minecraft 26.2 and 26.3.

- Commissions done, commissions per hour, HotM XP, XP per commission, powder gained and corpses looted
- Tips on what to do next, based on your active commissions and how long each kind usually takes you
- Waypoints with names and distances for your active commissions, and for an Emissary when one is ready to claim
- A green overlay on completed commissions in the Commissions menu
- Right-click a commission in the Commissions menu for a solid line to it. Right-click it again for the next closest spot

## Building on GitHub

Push this folder to a GitHub repository. The **Actions** tab builds a jar for each Minecraft version; open the finished run and download them under **Artifacts**.

## Installing

You need Fabric Loader and Fabric API. Unzip the artifact for your Minecraft version and put the jar in your `mods` folder.

In game, use `/widget` to turn on the **Commissions** and **Powders** widgets in the tab list. Then run `/comms hotm <your tier>`.

## Commands

| Command | What it does |
|---|---|
| `/comms menu` | Open the settings menu, where you can also drag the panel |
| `/comms` | Session and lifetime summary |
| `/comms hotm <1-10>` | Set your Heart of the Mountain tier |
| `/comms goal <xp>` | Count down HotM XP to a goal, with a time estimate |
| `/comms daily <n>` | Set how many commissions you already did today |
| `/comms tips` | Show every tip at once |
| `/comms stop` | Clear the route |
| `/comms hud`, `/comms hidetips` | Turn the panel or tips on and off |
| `/comms waypoints` | Turn the waypoints on and off |
| `/comms highlight` | Turn the green overlay on completed commissions on and off |
| `/comms scale <50-200>` | Change the panel size, in percent |
| `/comms delay <seconds>` | How long the tracker stays on after you put your mining tool away (default 60) |
| `/comms pos <x> <y>` | Move the panel |
| `/comms pause`, `/comms reset` | Pause or restart the session |
| `/comms setxp dwarven\|tunnels <n>` | Correct the XP per commission (-1 for automatic) |

## Navigation anywhere

| Command | What it does |
|---|---|
| `/nav <NPC name>` | Route to an NPC. Press Tab for names. If they are on another island, the route starts once you get there |
| `/nav <ore, crop or mob>` | Route to the closest spot, such as `/nav onyx` or `/nav royal mines mithril`. Run it again for the next one |
| `/nav <x> <y> <z>` | Route to coordinates on your current island. The height can be left out |
| `/nav stop` | Clear the route |

Outside the mines, a meter below the crosshair shows the direction, distance and percentage.

## How the numbers work

- **Commission XP is an estimate.** It uses the base reward for your tier plus the bonus for the first four commissions each day. Corpse XP is read from the loot message.
- **Powder** is the change in the tab list totals, so it includes powder from mining.
- **The tracker turns on** when you hold a pickaxe, drill or gauntlet in the Dwarven Mines, Glacite Tunnels or a Mineshaft. It turns off a minute after you stop. Commission progress keeps it on too.
- **Per-hour rates** only count time while the tracker is on.

## Hypixel's rules

Mods are used at your own risk. This one never clicks, moves or sends anything for you, but Hypixel treats any feature that isn't clearly allowed as disallowed.
Check the current [Allowed Modifications](https://support.hypixel.net/hc/en-us/articles/6472550754962/) page.

Not affiliated with Hypixel. Route map data: see `THIRD_PARTY.md`.
