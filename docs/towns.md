# Towns

[Back to the README](../README.md) · [Camps](camps.md) · [Settings](configuration.md) · [Plan](plan.md)

Buy a traveller camp and it's your town. For now a town has one stage, the Founding Camp. Growing it, yards to build in and villagers with jobs come later, see the [plan](plan.md).

## Getting one

1. Find a camp in new land. `/camps` shows the ones that were found.
2. Talk to the Camp Leader next to the fire: click, tap or hit them. They explain what a town is and what all four stages cost and give you.
3. Press **Buy this camp**. You see what you need and what you have.
4. Pick a name, look at the price once more, and say yes.

It costs 500 money and 16 bread, and you need 5 hours of playtime. Both are in the [settings](configuration.md#configyml). Closing a menu always means no, and costs nothing.

You can't buy a camp when:

- you already have a town, or gave one up in the last 7 days
- the server has 40 towns
- someone's land is less than 5 chunks from the fire, so there's no room

## Having one

`/town` opens your town from anywhere, and so does the Mayor, who used to be the Camp Leader.

| Command | What it does |
| --- | --- |
| `/town` | Your town: the stages, helpers, the name, giving it up. Also where you answer an invite |
| `/town helper add <player>` | Asks someone to help. They have to accept, and they have to be online |
| `/town helper remove <player>` | Takes a helper or an invite away |
| `/town abandon` | Gives the town up. Asks twice |

- **The land** is the 5 x 5 chunks around the fire. It's protected by Lands and doesn't use up your own land there.
- **Nobody can build in it yet**, also not the founder. That comes with the yards.
- **Helpers** can go in and use things like doors and chests. A town can have 3.
- **The name** can be changed once a week: 3 to 24 letters, digits, spaces, `'` and `-`. No two towns have the same name.
- **Giving it up** makes it a camp again that anyone can buy. You get nothing back.

People who build on the land of a camp that isn't sold yet get a warning, because whoever buys the camp gets everything on it.

## For staff

Everything is in `/femtowns menu`, behind the bell in the bottom corner. The commands do the same. `<town>` is its name or its founder. Put names with spaces in `"quotes"`.

| Command | What it does |
| --- | --- |
| `/femtowns list [page]` | Every town, with when the founder was last online. In red after 45 days. Nothing happens by itself |
| `/femtowns info <town>` | Founder, helpers, stage, what was paid, and if its land is still protected |
| `/femtowns tp <town>` | Takes you there |
| `/femtowns allow <player>` | Lets someone buy one camp without the 5 hours or the 7 days |
| `/femtowns transfer <town> <player>` | Gives it to someone else. Asks for `confirm` |
| `/femtowns rename <town> <name>` | Changes the name, without the weekly wait |
| `/femtowns helper <town> add\|remove <player>` | Changes the helpers |
| `/femtowns remove <town>` | Ends it. It's a camp again, and nobody gets anything back. Asks for `confirm` |
| `/femtowns repair <town>` | Checks access, the land in Lands and the villagers. Safe to do as often as you like |

Who changed what is in the console and the database.

## When something goes wrong

- **The server stops while someone is buying.** If nothing was paid yet, it's a camp again. If it may have been paid, they get the town, and the console says so. The worst that can happen is that someone gets a camp for free.
- **The land is gone in Lands**, because the server crashed before Lands saved it or someone deleted it there. It's made again when the founder joins. Until then only the camp itself is protected. If it can't be made again, the console says why. Fix that, then use `/femtowns repair` while the founder is online.
- **The world is replaced.** Its towns are left out of everything. They stay in the database, but are never built into the new world.
