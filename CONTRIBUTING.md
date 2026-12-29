# Contributing to FemTowns

Start here if you're new to the code. Read these next:

- [docs/plan.md](docs/plan.md): what we're building, and in what order.
- [docs/architecture.md](docs/architecture.md): where things are in the code, and where new things go.
- [docs/testing.md](docs/testing.md): how to test, and the checklist for each milestone.
- [How the Fem plugins fit together](https://github.com/Femboy-Hangout/FemItems/blob/main/docs/plugin-ecosystem.md): the other plugins, and how to deploy.

## Setup

1. Install a **Java 25** JDK (IntelliJ: *File → Project Structure → SDK → Download JDK*, version 25).
2. Clone the repo and open the folder in IntelliJ IDEA. It's a Maven project.
3. Build with `./mvnw clean verify` (Windows: `.\mvnw.cmd clean verify`). The jar is `target/femtowns-<version>.jar`.

The live tests also need a Lands jar, see [Running them](docs/testing.md#running-them).

## Rules that matter most

- **One milestone at a time**, in the order of the [plan](docs/plan.md#milestones).
- **Never lose money, items or player builds.** Payments and handing out items are all or nothing, also when the server stops halfway.
- **Bedrock from the start.** Every menu is also a form, every villager can be tapped, nothing needs a chat click. See [Bedrock](docs/plan.md#bedrock-every-milestone).
- **Folia safety.** Never use `Bukkit.getScheduler()`, `BukkitRunnable` or `entity.teleport(...)`. Use the global, region, entity or async scheduler and `teleportAsync`. Shared state is an immutable snapshot in a `@Volatile` field, or a concurrent collection.
- **Only `LandsTowns` changes things in Lands**, so a Lands update breaks one file at most.
- **Never load or generate terrain from the plugin.** It's what makes the SMP lag. Camps come along with land that players generate themselves. Only the staff commands `tp` and `findcamp` may, for the bit of land they take you to.
- **No sentences in code.** Every text goes in `messages.yml` (staff texts under `admin:`), in MiniMessage. Write it like you'd say it to a player.
- **Scoreboards and tab list belong to TAB.** Offer placeholders, never draw your own.
- **Never rewrite a server's config.** New settings get a default in the bundled file, and missing ones are reported.
- **Staff permissions are off by default**, also for ops.
- **Bump the version** in `pom.xml` on every change: patch for fixes, minor for a new feature or milestone.
- **Privacy.** No player names or UUIDs in commits, docs, release notes or test data. No paid jars in the repo.

## Naming

| What | How | Example |
| --- | --- | --- |
| Permission | `femtowns.<what>` | `femtowns.use`, `femtowns.admin` |
| Placeholder | `%femtowns_<what>%` | `%femtowns_stage%` |
| Saved data on entities and chunks | `femtowns:<what>` | `femtowns:town`, `femtowns:role` |
| Entity tag | `femtowns.<what>` | `femtowns.resident` |
| Building file | `<style>/<building>.nbt` | `plains/smithy.nbt` |
| Message and setting keys | lowercase with dashes | `claim.not-enough-money` |
| Unit test | `<Class>Test` | `LandNamesTest` |
| Live test | `<Feature>IT` | `CampsIT` |

After the first release, saved keys and ids never change. Existing towns depend on them.

## Keeping the docs up to date

**Every change that players or staff can notice updates the docs in the same commit.** A feature isn't done until it's documented.

| You changed | Update |
| --- | --- |
| A command or permission | README: Commands and Permissions |
| Something players see or do | README: For players, and the feature's guide |
| A setting, text or saved data | `docs/configuration.md` |
| A feature | Its guide, see [Docs](docs/plan.md#docs) |
| What's planned, decided or finished | [docs/plan.md](docs/plan.md) |
| Code structure or the Lands hook | [docs/architecture.md](docs/architecture.md) |
| Tests, or a new pitfall | [docs/testing.md](docs/testing.md) |
| Anything at all | [handoff.md](handoff.md): what changed, why, how it was tested, what's open |

Sections and guides that don't exist yet are made by the first change that needs them.

## Workflow

1. Pick the next thing from the [plan](docs/plan.md).
2. Make the change with its tests and docs, and bump the version.
3. Run the unit tests, then the live tests on Paper and Folia.
4. Try it on the test server, on Java and Bedrock.
5. Commit with a message that says what changed, e.g. `FemTowns 0.3.0: travellers set up camp in the wild`.
6. After a milestone, go through its checklist and get a go-ahead before starting the next.

Nothing goes on the SMP before the test server, and a second developer reviews changes to money or items first.
