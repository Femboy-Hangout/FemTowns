# Towns

[Back to the README](../README.md) · [Camps](camps.md) · [Settings](configuration.md) · [Plan](plan.md)

Buy a traveller camp and it's your town. Grow it to a Homestead and you get houses, a well, a farm and a yard to build in. From then on it costs a little every week. After that it can become a Township. The last stage comes later, see the [plan](plan.md).

## Getting one

1. Find a camp in new land. `/camps` shows the ones that were found.
2. Talk to the Camp Leader next to the fire: click, tap or hit them. They explain what a town is and what all four stages cost and give you. Click a stage to see it on its own page. Stage 4 can only be looked at for now.
3. Press **Buy this camp**. You see what you need and what you have.
4. Pick a name, look at the price once more, and say yes.

It costs 500 money and 16 bread, and you need 5 hours of playtime. Both are in the [settings](configuration.md#configyml). Closing a menu always means no, and costs nothing.

You can't buy a camp when:

- you already have a town, or gave one up in the last 7 days
- the server has 40 towns
- three towns were bought already that day, by anyone. You're told how many hours to wait
- someone's land is less than 5 chunks from the fire, so there's no room

## Having one

`/town` opens your town from anywhere, and so does the Mayor, who used to be the Camp Leader.

| Command | What it does |
| --- | --- |
| `/town` | Your town: growing it, the yard, its colour, its purse, the workers, the stages, helpers, the name, giving it up. Also where you answer an invite |
| `/town helper add <player>` | Asks someone to help. They have to accept, and they have to be online |
| `/town helper remove <player>` | Takes a helper or an invite away |
| `/town abandon` | Gives the town up. Asks what to do with the yard, and then twice if you're sure |

- **The land** is the 5 x 5 chunks around the fire. It's protected by Lands and doesn't use up your own land there.
- **You can't build in it** until it's a Homestead, and then only in the yard.
- **Helpers** can go in, use things like doors and chests, hand in materials, and build in the yard. A town can have 3.
- **The name** can be changed once a week: 3 to 24 letters, digits, spaces, `'` and `-`. No two towns have the same name.
- **Giving it up** makes it a camp again that anyone can buy. You get nothing back. The houses stay, and the next founder pays everything they cost, without the materials. What's in the purse is gone. You choose what happens to [the yard](#giving-up-and-the-yard).

People who build on the land of a camp that isn't sold yet get a warning, because whoever buys the camp gets everything on it.

## Growing to a Homestead

1. Open `/town` and press **Grow to a Homestead**.
2. Bring 256 logs of any wood and 128 cobblestone, and click them to hand them in. A little at a time is fine, and helpers can do it too. Items with a name don't count.
3. Pick the town's colour, for the banners, beds, carpets and the scarecrow. You can change it later.
4. Press **Start building**, look at the price once more (2,500 money), and say yes.

The buildings go up around the camp one after the other, within about a minute. First the land gets flat, as high as the campfire, so trees, hills and anything you built there before disappear. Around it a slope goes up or down to the land next to it. Only the camp in the middle stays. Pets, villagers and boats on those spots are brought to the campfire. If there's a chest with items in the way, nothing is paid and you're told where it is.

**The yard** is 16 x 16 blocks, flat, south-east of the campfire. You and your helpers can build there, from the bottom of the world to the top. There's a lantern post on every corner, and a sign at the one closest to the campfire. You can take those away, they don't come back. Forgot where it is? `/town` says the coordinates of its middle, and **Show the yard** draws green sparks around it for a minute. Nothing else in the town can be changed, and water, pistons and trees can't cross the yard's edge.

What it costs is in the [settings](configuration.md#configyml).

## Growing to a Township

It works the same way: `/town`, **Grow to a Township**. It takes 512 logs, 256 stone bricks, 64 iron ingots and 7,500 money.

You get a smithy, a stable, a market and a third house, on the two sides of the camp that were still empty. There's a second worker, and [the smith](#the-smith), [the stablehand](#the-stable) and [the explorer](#the-explorer) move in. The innkeeper has a third meal.

**A second yard** of 16 x 16 opens in the north-west, with its own posts and sign. The one you have stays as it is. You can't carry water or push blocks from one to the other.

## Growing to a Market Town

The last stage, again with **Grow to a Market Town** in `/town`. It takes 512 stone bricks, 128 iron ingots, 32 diamonds and 20,000 money.

You get a town hall in the north-east, a guard house with a tower you can climb in the south-west, and a gate over the road south. A guard keeps watch at the tower. Your two yards aren't touched.

- There's work for all five [workers](workers.md).
- [The trader](#the-trader) has something rare every week, and there's only one of it.
- [The smith](#the-smith) is 20 percent cheaper, for everyone.
- Meals from the innkeeper work twice as long.
- [The explorer](#the-explorer) knows bigger places too.
- The weekly upkeep goes up to 600 money.

## The smith

From Township on there's a smith in the smithy. Hold something worn, talk to them, and they repair it for money. It keeps its enchantments, and it doesn't get more expensive to use on an anvil later. Anyone can come by, also from another town.

The better the gear, the more it costs, and half worn costs half. The prices are in the [settings](configuration.md#configyml).

## The stable

Three horses stand in the stable of a Township. The better one is, the faster it is, the higher it jumps and the more it costs: 250, 500 or 1,000 money. Click one, or talk to the stablehand, to see what it can do.

- Everyone can buy one a week, in all towns together. New horses come every Monday, and every town has others.
- You get it as an item. Use that on the ground where you want to let the horse out. It's tame, it's yours, and it has a saddle. It needs 3 x 3 blocks of room.
- You can sell the item to someone else: whoever uses it owns the horse.
- Every founder gets one horse for free, once ever.

## The explorer

On the market of a Township there's an explorer who knows places nobody has seen yet. Pick what you're looking for, and you hear which way it is from the town and about how far, at most 5,000 blocks.

- For 100 money: a shipwreck, ruined portal, desert temple, igloo or traveller camp.
- In a Market Town also for 500: an ocean monument, trail ruins, trial chambers or a woodland mansion.
- You only pay when there is one. Not every town has an igloo or a desert temple around.
- Everyone can ask once a day, in all towns together. Forgot where it was? Talk to the explorer again.
- A town never gives the same place twice. Someone else can still get there before you.

## The trader

Every town has a trader next to the fire, also a small camp once it's yours. Click him to see what he has. He sells things for building and decorating that you don't find in the spawn shop, for money, and never buys anything.

- He has 3 different goods in a camp and one more for every stage. In a Market Town there's something rare too.
- Every Monday he gets new ones, and every town has others. So visiting other towns is worth it: anyone can buy.
- He has 5 of each a week, and you can buy 2 of the same. Of something rare there's 1.

What he sells and for how much is in [`trades.yml`](configuration.md#tradesyml).

## The innkeeper

He's next to the fire too. A meal costs 25 money and you eat it right there. You're full, and it does something for a while. You can have one an hour, no matter in which town.

| Meal | From | What it does |
| --- | --- | --- |
| Traveller's stew | Camp | You're faster for 10 minutes |
| Miner's breakfast | Homestead | You dig faster for 10 minutes |
| Hearty pie | Township | You don't get hungry for 20 minutes |

## The worker

From Homestead on there's a worker at the fire too. You pick what they do, and they make logs, food, cobblestone or wool while you're away. See [Workers](workers.md).

## The weekly upkeep

A camp is free. A Homestead costs 150 money a week, and the first week is part of its price. Later stages cost more: 300 and 600.

The town pays from its own purse, never from your money. Open `/town`, press **The town's purse** and put in one week or fill it up. Four weeks fit in it. Helpers can put money in too. You can't take it out again.

When the purse can't pay for a week, the town pauses. It can't grow then, the trader, innkeeper, smith, stable and explorer are closed, and the [workers](workers.md) stop. It stays protected, you can still build in your yard, and nothing is deleted. There's no debt: put in one week and it goes on right away. Weeks the server was off aren't charged.

The founder gets a message when the town is paused and once a week after that. After 4 weeks without upkeep staff get one too, and they decide. Nothing happens by itself.

## Giving up and the yard

If your town has a yard, you choose what happens to it:

- **Leave it.** Whoever comes next finds your builds.
- **Clear it.** After 3 days everything in it is deleted, from the bottom of the world to the top, chests and what's in them too. The ground goes back to how it was before the town got its yard. Ore that was mined doesn't come back.

Until those 3 days are over you can get your things. The land isn't protected anymore, so others can get in too. Changed your mind? `/town` has a button to keep the yard as it is. Your helpers get a message, also when they join later.

The camp isn't for sale until the yard is cleared or you stopped it. Players and animals in the yard are brought to the campfire first. Frames, armor stands, boats and minecarts in it are deleted.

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
| `/femtowns setstage <town> <stage>` | Moves a town up to 2, 3 or 4 (Homestead, Township, Market Town) without anyone paying. It says what will happen first, and does it with `confirm`. What was handed in is gone, and it can't go back down. It counts as if it was paid, so whoever buys the town later pays the normal price. A paused town has to pay first |
| `/femtowns wait <town>` | Leaves a town that doesn't pay alone for 4 more weeks |
| `/femtowns skipdays town <town> <days>`, `/femtowns skipdays camp <number> <days>` | **Only for test servers.** As if days went by for a town's upkeep and workers, or for a yard that's going to be cleared |
| `/femtowns repair <town>` | Checks access, the land in Lands and the villagers, and puts back what's missing from the houses. In a town from before 0.13.0 it also makes the land flat, and a yard nobody did anything in. Houses that are there keep their height. Never touches what's in a yard, it only adds the lantern posts if the yard never got them. Safe to do as often as you like |

Who changed what is in the console and the database.

**A town that didn't pay for 4 weeks** gives every staff member a message, when it happens and then once a day while someone has to decide. It says which town, whose, how long, when the founder was last online and where it is. The console says it too. In `/femtowns menu` and `/femtowns list` it's at the top in red. Open it there and press **Decide about the upkeep**: leave it for 4 more weeks, put it up for sale, give it to someone, or remove it. For sale means it's a camp again with its houses. Removed means the camp can't be bought anymore either.

## When something goes wrong

- **The server stops while someone is buying.** If nothing was paid yet, it's a camp again. If it may have been paid, they get the town, and the console says so. The worst that can happen is that someone gets a camp for free.
- **Something is paid, but the database can't save it** (a full disk, for example). Normally the money comes back. If that can't be saved either, the player hears that they get it after the next restart, and the console says not to refund them. Fix the disk first, then restart.
- **The server stops while a town grows.** Building goes on after the restart. If it stopped in the middle of paying, the town grows, and the console says so.
- **The server stops while someone fills the purse.** The money is in the purse after the restart, and the console says so. If it was never taken, it was free.
- **The server stops while someone buys from the trader or the stable.** They get it a few seconds after they join again, and the console says so. If the money was never taken, it was free.
- **The server stops right after someone lets out a horse.** Like with a spawn egg, the last moments before a crash can be lost: the item can be back, or very rarely the horse can be gone.
- **The server stops while someone asks the explorer.** Nothing was paid, or they can hear their tip again from the explorer.
- **The server stops while someone takes something from a worker.** They have it, or get it a few seconds after they join again.
- **The server stops while a yard is cleared.** It goes on a few seconds after the restart.
- **The land is gone in Lands**, because the server crashed before Lands saved it or someone deleted it there. It's made again when the founder joins. Until then only the camp itself is protected. If it can't be made again, the console says why. Fix that, then use `/femtowns repair` while the founder is online.
- **The world is replaced.** Its towns are left out of everything. They stay in the database, but are never built into the new world.
