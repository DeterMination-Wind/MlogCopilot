package mlogcopilot.knowledge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Curated built-in knowledge packs: core Mlog pitfalls, LogicSugar encapsulated blocks, and practical patterns. */
final class BuiltinKnowledgePacks{
    private BuiltinKnowledgePacks(){
    }

    static List<KnowledgePack> all(){
        List<KnowledgePack> packs = new ArrayList<>();
        packs.add(corePitfalls());
        packs.add(logicSugarBlocks());
        packs.add(practicalPatterns());
        return packs;
    }

    private static KnowledgePack corePitfalls(){
        String packId = "core-pitfalls";
        List<KnowledgeEntry> entries = new ArrayList<>();

        entries.add(new KnowledgeEntry(
            packId,
            "ubind-spawn-order",
            "ubind spawn-order & mid-list death swap-and-pop trap",
            "Why ubind order is NOT spatial, how dying units shift indices, and how to iterate safely.",
            Arrays.asList("ubind", "unit", "dead", "swap", "pop", "flag", "controller", "loop"),
            "# ubind Spawn-Order & Mid-List Death Trap\n"
                + "1. `ubind @type` cycles through the team's internal unit list in **spawn/list order** — NOT nearest-first and NOT sorted by coordinates.\n"
                + "2. **Mid-list death shift (swap-and-pop)**: When any unit dies, Mindustry removes it from the internal list by moving the last unit into the dead unit's slot (or shifting subsequent elements). Therefore:\n"
                + "   - Never assume the N-th `ubind` is the same unit as last tick.\n"
                + "   - Never rely solely on `first = @unit` without checking `sensor dead first @dead`: if `first` dies during your scan loop, `@unit === first` will NEVER become true again and your scan loop will spin forever!\n"
                + "3. **Safe vanilla scan pattern**:\n"
                + "   - Check `jump none strictEqual @unit null` immediately after `ubind`.\n"
                + "   - Record `first = @unit`, and on every iteration check BOTH `jump done strictEqual @unit first` AND `sensor firstDead first @dead` (if `firstDead != 0`, break or reset `first = @unit` with an iteration counter cap!).\n"
                + "   - Always include an explicit loop iteration cap (e.g. `maxScan = 48`) so a shifting list can never cause an infinite loop.\n"
                + "4. **If LogicSugar is installed**: Prefer `unitbind`, `unitnext`, `unitfor`, and `unitpool` instead of hand-written `ubind` loops — they handle unique processor ownership flags, dead-unit replacement, and O(1) slot dispatch automatically.\n",
            false
        ));

        entries.add(new KnowledgeEntry(
            packId,
            "unit-ownership-flags",
            "Unit ownership flags, @controlled checks & dead-unit recovery",
            "Preventing multiple processors from fighting over the same unit and cleaning up dead units.",
            Arrays.asList("unit", "flag", "controller", "ubind", "ucontrol", "unbind", "dead", "multi-processor"),
            "# Unit Ownership, Flags & Multi-Processor Safety\n"
                + "1. **Unique processor ID flag**: `floor(@thisx) * 1000 + floor(@thisy) + 1` (never `0`, since `0` means unflagged/free). In mlog: `op floor x @thisx 0`; `op mul uid x 1000`; `op floor y @thisy 0`; `op add uid uid y`; `op add uid uid 1`. This matches LogicSugar's `__ls_ub_uid` and guarantees two processors on the same map never collide.\n"
                + "2. **Claiming an idle unit**: Before claiming `@unit`, check:\n"
                + "   - `sensor dead @unit @dead` (must be `0`)\n"
                + "   - `sensor flag @unit @flag` (must be `0`, or already equal to your `uid`)\n"
                + "   - `sensor ctrl @unit @controlled` (must be `0` for a free unit; `1`=processor, `2`=player, `3`=command. Do NOT rely on `@controller` for this: it returns a controlling building only for LogicAI and returns the unit itself for free/player units.)\n"
                + "3. **Re-validating held units**: Before issuing `ucontrol` to a previously stored unit handle `u`, always re-check `sensor dead u @dead` and `sensor flag u @flag` (if `dead != 0` or `flag != uid`, clear the slot and recruit a replacement).\n"
                + "4. **Releasing units**: Always call `ucontrol flag 0` and `ucontrol unbind` when releasing a unit so other processors or players can use it.\n"
                + "5. **Custom flag layouts**: If a program uses its own `@unit.flag` numbering (for example a header like `123` plus slot `mod 1000`), that is a separate protocol from LogicSugar's `__ls_ub_uid` ownership. Do not mix custom flags with `unitbind`/`unitnext`/`unitfor`/`unitpool` ownership cards on the same units; those cards only recognize nonzero flags equal to `__ls_ub_uid`. Pick one protocol and keep it consistent.\n",
            false
        ));

        entries.add(new KnowledgeEntry(
            packId,
            "execution-timing-ipt",
            "Processor speed (ipt), 1000-instruction limit & @counter timing",
            "Instruction-per-tick budgets, tick boundaries, wait, end, and flush side effects.",
            Arrays.asList("ipt", "counter", "wait", "end", "limit", "1000", "performance", "tick", "printflush", "drawflush"),
            "# Execution Timing, IPT & Limits\n"
                + "- **Hard instruction limit**: 1000 instructions max per processor (`LParser` silently truncates past 1000).\n"
                + "- **Instructions per tick (60 ticks/sec)**: Micro Processor = 2 ipt (120/s), Logic Processor = 8 ipt (480/s), Hyper Processor = 25 ipt (1500/s). World Processor has configurable ipt.\n"
                + "- **Instruction cost**: Every executed line costs 1 instruction (except labels and comments). `end` jumps `@counter` back to `0`.\n"
                + "- **Tight loops**: A backward jump without `wait` runs as fast as ipt allows — good for quick unit scanning, but add `wait` when polling slow state (like reactor heat or factory items) to avoid wasting CPU or flickering messages.\n"
                + "- **Flush rules**: `print` appends to an internal text buffer until `printflush message1` (which also clears the buffer). `draw` queues up to 256 draw ops until `drawflush display1`.\n"
                + "- **Timestamps**: `@time` is milliseconds (double); `@tick` is ticks since map load; `@second` is seconds.\n",
            false
        ));

        entries.add(new KnowledgeEntry(
            packId,
            "op-sensor-control-traps",
            "strictEqual vs equal, v160 read() null, angles & ulocate order",
            "Common Mlog runtime gotchas that silently break scripts.",
            Arrays.asList("strictEqual", "null", "NaN", "read", "write", "ulocate", "angle", "sensor", "control"),
            "# Common Mlog Runtime Traps\n"
                + "1. **`null` vs `0` comparison**: In Mlog, `equal 0 null` is **TRUE**! Always use `strictEqual` (`jump noUnit strictEqual @unit null`) when checking if a unit, building, or memory read is `null`.\n"
                + "2. **Mindustry v160.1 `read` out-of-bounds**: Reading outside a memory cell/bank (or address `-1`) returns `null` in v160.1+ (older versions returned `NaN`). Always validate bounds before `read`.\n"
                + "3. **Angles & trig**: All Mlog trig (`sin`, `cos`, `tan`, `angle`, `angleDiff`) uses **degrees** (0° = East/+X, 90° = North/+Y), NOT radians.\n"
                + "4. **`ulocate` parameter order**:\n"
                + "   - `ulocate building <group> <enemy:true|false> 0 outx outy found building`\n"
                + "   - `ulocate ore core true @copper outx outy found building` (note: `group` and `enemy` are ignored for `ore`, ore item is arg 3).\n"
                + "   - `ulocate damaged core true 0 outx outy found building`\n"
                + "   - `ulocate spawn core true 0 outx outy found building`\n"
                + "5. **Copying object handles**: Always copy unit/building/string references with `set dst src` (NEVER `op add dst src 0`, which coerces objects to `0` or `1`!).\n"
                + "6. **Item/liquid/unit literals**: Always prefix built-in content with `@` (`@copper`, `@poly`, `@cryofluid`, `@thorium-reactor`, `@unit`, `@this`).\n",
            false
        ));

        return new KnowledgePack(
            packId,
            "mlogcopilot.kb.pack.core-pitfalls.title",
            "Core Mlog Pitfalls",
            "mlogcopilot.kb.pack.core-pitfalls.desc",
            "ubind spawn-order/death shift, unit flags, strictEqual null, ipt timing, and v160 traps.",
            true,
            false,
            KnowledgePack.SourceType.BUILTIN,
            entries
        );
    }

    private static KnowledgePack logicSugarBlocks(){
        String packId = "logicsugar-blocks";
        List<KnowledgeEntry> entries = new ArrayList<>();

        entries.add(new KnowledgeEntry(
            packId,
            "overview-and-preference",
            "LogicSugar overview, destIndex=0 & reserved namespaces",
            "Core rules when generating LogicSugar blocks that compile to vanilla Mlog.",
            Arrays.asList("logicsugar", "sugar", "blockend", "destIndex", "compile", "overview"),
            "# LogicSugar Encapsulated Blocks Overview\n"
                + "LogicSugar compiles structured high-level blocks directly into 100% vanilla-compatible Mlog (<= 1000 instructions).\n"
                + "- **Always prefer LogicSugar blocks** over hand-rolled `ubind` loops, raw `jump` spaghetti, or manual memory offset math whenever LogicSugar is available.\n"
                + "- **`destIndex` placeholder**: For all block-opening cards (`ifbegin`, `whilebegin`, `forbegin`, `switchbegin`, `unitfor`, `funcdef`), pass `0` for `<destIndex>` and close every block with `blockend`. `SugarCompiler` automatically pairs innermost `blockend` and recomputes all jump targets.\n"
                + "- **Empty slot placeholder**: Use `~` for omitted optional tokens in fixed-width cards (e.g., `funccall foo \"1, 2\" ~`, `unitpoolop squad bind 0 ~ ~`).\n"
                + "- **Reserved names (NEVER write to)**: `__ls_*`, `_0`, `_1`, ... (Expr temps), and `@__*` (compile-time constants).\n"
                + "- **Raw text mode rules**: Use vanilla `set`/`op`/`sensor` for assignments and math (do NOT emit bare `x = a + b` lines, and do NOT use `vault1.x` dot-access inside raw `ucontrol`—use `sensor vx vault1 @x`). Use `expr \"...\"` / `exprsc \"...\"` inside `ifbegin`/`elif`/`whilebegin`/`forbegin` and `return \"<expr>\"`.\n"
                + "- **Unsupported syntax**: No bitwise OR `|` in Expr, no `foreach` (use `unitfor`), no recursive `funcdef`. `const` only accepts numeric or quoted string literals (NOT `@item` content literals) and only expands inside Expr/`printfmt`.\n",
            false
        ));

        entries.add(new KnowledgeEntry(
            packId,
            "unit-control-blocks",
            "Advanced Unit Control: unitbind, unitnext, unitfor, unitfree, unitpool, unitpoolop, flaglayout",
            "Preferred encapsulated unit control & unit pool blocks with automatic flagging and death recovery.",
            Arrays.asList("unitbind", "unitnext", "unitfor", "unitfree", "unitpool", "unitpoolop", "flaglayout", "unit", "ubind"),
            "# LogicSugar Advanced Unit Control Blocks (PREFERRED)\n"
                + "LogicSugar automatically assigns a unique processor flag `__ls_ub_uid = floor(@thisx) * 1000 + floor(@thisy) + 1` (`0` = free), preventing multi-processor fights and handling dead-unit recovery. Do not mix this protocol with custom `@unit.flag` header/slot numbering on the same units.\n\n"
                + "## 1. Single-Unit Control\n"
                + "- `unitbind <type> <var> [normal|strict|force]`\n"
                + "  Persistently claims 1 free unit of `<type>` into `<var>` (re-checks held unit on re-entry; recruits new one if dead/lost). Mode defaults to `normal` (omit when normal; `strict` requires `flag==0`; `force` steals).\n"
                + "  Example:\n"
                + "  ```\n"
                + "  unitbind @poly u\n"
                + "  ifbegin u strictEqual null 0\n"
                + "      end\n"
                + "  blockend\n"
                + "  ucontrol move @thisx @thisy 0 0 0\n"
                + "  ```\n"
                + "- `unitnext <type> <var> [normal|strict|force]`\n"
                + "  Claims the next free unit for one-shot dispatch and releases local ownership reference.\n"
                + "- `unitfree <var>`\n"
                + "  Clears the unit's flag back to `0` and releases it.\n\n"
                + "## 2. Multi-Unit Squad Loop (`unitfor`)\n"
                + "- `unitfor <count> <type> <var> 0 [normal|strict|force]` ... `blockend`\n"
                + "  Iterates and claims up to `<count>` units of `<type>`. For constant `count` in `1..16`, compiles to an O(1) `@counter` slot jump table with a 500ms replenishment cooldown and dead-unit replacement! Inside the body, `<var>` holds the bound unit (and `@unit` is bound to it).\n"
                + "  Example (4-poly mining/delivery squad):\n"
                + "  ```\n"
                + "  unitfor 4 @poly u 0\n"
                + "      ucontrol approach @thisx @thisy 6 0 0\n"
                + "  blockend\n"
                + "  ```\n\n"
                + "## 3. Compile-Time Unit/Value Pool (`unitpool` + `unitpoolop`)\n"
                + "- Declaration (0 runtime instructions):\n"
                + "  `unitpool <name> <size> <unit|value> [bounds]`\n"
                + "  Declares a register-backed pool (`size <= 4`: branchless `select` chain; `size >= 5`: O(1) `@counter` jump table). Add `bounds` to guard out-of-range indices.\n"
                + "- Operations:\n"
                + "  `unitpoolop <pool> <op> <arg1> <arg2|~> <result|~>`\n"
                + "  Supported `<op>` values:\n"
                + "  - `bind`: `unitpoolop squad bind i ~ ~` (binds slot `i` to `@unit`)\n"
                + "  - `set`: `unitpoolop squad set i @unit ~` (stores handle/value into slot `i`)\n"
                + "  - `get`: `unitpoolop squad get i ~ outVar` (reads slot `i` into `outVar`)\n"
                + "  - `readFlag`: `unitpoolop squad readFlag i ~ flagOut`\n"
                + "  - `writeFlag`: `unitpoolop squad writeFlag i newFlag ~`\n"
                + "  - `syncTo`: `unitpoolop squad syncTo cell1 0 ~` (syncs pool to memory starting at base)\n"
                + "  - `syncFrom`: `unitpoolop squad syncFrom cell1 0 ~`\n\n"
                + "## 4. Structured Flag Bit-Fields (`flaglayout`)\n"
                + "- `flaglayout <name> \"<spec>\"` (0 runtime instructions)\n"
                + "  Packs/unpacks multiple fields into `@unit.flag` (53-bit binary or `dec` 15-digit decimal), used in Expr via `name.get(...)`, `name.set(...)`, `name.pack(...)`, `name.extract(...)`.\n",
            false
        ));

        entries.add(new KnowledgeEntry(
            packId,
            "structured-control-flow",
            "Structured Control Flow: ifbegin, elif, else, forbegin, whilebegin, switchbegin",
            "Exact line-format syntax for LogicSugar structured branches, loops, switches, expr and exprsc.",
            Arrays.asList("ifbegin", "elif", "else", "forbegin", "whilebegin", "switchbegin", "case", "default", "break", "continue", "blockend", "expr", "exprsc"),
            "# LogicSugar Structured Control Flow\n"
                + "Always pass `0` as `<destIndex>` and close every opening block with `blockend`.\n\n"
                + "## If / Elif / Else\n"
                + "- Simple compare: `ifbegin <val> <op> <cmp> 0` / `elif <val> <op> <cmp>` / `else` / `blockend`\n"
                + "  (`op`: `equal`, `notEqual`, `lessThan`, `lessThanEq`, `greaterThan`, `greaterThanEq`, `strictEqual`, `always`)\n"
                + "- Expression / short-circuit: `ifbegin expr \"a > 0 && b < 10\" 0` or `ifbegin exprsc \"a > 0 && b < 10\" 0`\n"
                + "  (`exprsc` compiles to pure short-circuit jumps without temp math; only takes operands + comparisons `== != === < > <= >= && || !`, no arithmetic inside `exprsc`!)\n\n"
                + "## While Loop\n"
                + "- `whilebegin <val> <op> <cmp> 0` ... `blockend`\n"
                + "- `whilebegin expr \"<cond>\" 0` or `whilebegin exprsc \"<cond>\" 0` ... `blockend`\n"
                + "- Infinite loop: `whilebegin x always false 0` ... `blockend`\n"
                + "- Supports `break` and `continue`.\n\n"
                + "## For Loop\n"
                + "- `forbegin <var> <init|~> <step|~> <op> <cmp> 0` ... `blockend`\n"
                + "- Example: `forbegin i 0 1 lessThan @links 0` ... `blockend`\n"
                + "- Expression condition: `forbegin i 0 1 expr \"i < n\" 0` ... `blockend`\n\n"
                + "## Switch\n"
                + "- `switchbegin <val> 0` (auto jump-table for integer cases with span <= 255)\n"
                + "- Inside: `case <val>`, `default`, `break`, closed by `blockend`.\n",
            false
        ));

        entries.add(new KnowledgeEntry(
            packId,
            "functions-consts-printfmt",
            "Functions (funcdef/funccall/return), const, comment & printfmt",
            "Reusable subroutines, compile-time constants, and formatted printing in LogicSugar.",
            Arrays.asList("funcdef", "funccall", "return", "const", "comment", "printfmt"),
            "# Functions, Constants & Formatted Print\n"
                + "## Functions (non-recursive)\n"
                + "- Definition:\n"
                + "  `funcdef <name> <p1,p2|~> <void|value> 0`\n"
                + "  ... body ...\n"
                + "  `return \"<expr>\"`  (use `return \"\"` for void)\n"
                + "  `blockend`\n"
                + "- Call:\n"
                + "  `funccall <name> \"<arg1>, <arg2>\" <resultVar|~>`\n"
                + "  (Use `~` as `<resultVar>` for void calls.)\n\n"
                + "## Constants & Comments\n"
                + "- `const <NAME> <numeric-or-quoted-string>` — compile-time constant substitution inside Expr/`printfmt` (0 runtime instructions; do NOT pass `@item` content literals like `@silicon`).\n"
                + "- `comment \"<text>\"` — preserved comment card.\n\n"
                + "## Formatted Print (`printfmt`)\n"
                + "- `printfmt \"HP: {hp}/{maxHp}\\nUnits: {count}\"`\n"
                + "  Compiles to a clean sequence of `print` instructions! Always follow with `printflush message1`.\n\n"
                + "## Expressions Inside `expr` / `return`\n"
                + "- Inside `ifbegin expr \"...\" 0`, `whilebegin expr \"...\" 0`, `forbegin ... expr \"...\" 0`, and `return \"...\"`: supports `+ - * / // % %% ^ & xor << >> >>> == != === < > <= >= && || ! ? : -x ~x`, math builtins (`abs`, `floor`, `ceil`, `round`, `sqrt`, `min`, `max`, `sin`, `cos`, `angle`, `len`), and sensor dot-access (`vault1.copper`, `@unit.health`).\n"
                + "- For standalone variable updates in text output, always use vanilla `set`, `op`, and `sensor`.\n",
            false
        ));

        entries.add(new KnowledgeEntry(
            packId,
            "arrays-and-data-structures",
            "Arrays, Matrix, Span, Record & Containers (stack/queue/map/uset/list/heap)",
            "Compile-time memory layout declarations and v5 container ABI.",
            Arrays.asList("array", "matrix", "arrayinit", "span", "record", "stack", "queue", "deque", "map", "uset", "list", "heap", "bitset", "datacall", "constants"),
            "# Arrays, Memory Spans & Data Structures\n"
                + "All declaration cards emit 0 runtime instructions.\n"
                + "- `array <name> <mem> <base> <size>` -> access via `buf[i] = val` / `x = buf[i]` and `len(buf)`.\n"
                + "- `matrix <name> <mem> <base> <rows> <cols>` -> row-major `m[r][c]`.\n"
                + "- `arrayinit <array> <v0> <v1> <v2> <v3> <v4> <v5> <v6> <v7>` (fixed 8 numeric slots; pad unused slots with `~`)\n"
                + "- `span <name> \"cell1 + cell2\"` -> virtual contiguous memory across multiple equal-sized cells/banks.\n"
                + "- `record <name> <f1> <f2> ...` (up to 8 fields, pad unused with `~`) -> register-backed struct (`p.x = 10`, zero memory cost, preserves handles/strings/`null`).\n"
                + "- Containers: `stack`, `queue`, `deque`, `list`, `heap`, `bitset`, `map` (2*cap slots, call `map_clear` first), `uset` (call `set_clear` first), `chain` (2*size slots, call `chain_init` first).\n"
                + "- `datacall <op> <dest|~> \"<args>\"` (v5 ABI: failure returns `-1`, boolean queries return `0`/`1`).\n"
                + "- Compile-time Expr constants (`@__*`): `@__UNKNOWN__`(0), `@__GROUND__`(1), `@__AIR__`(2), `@__NAVAL__`(3), `@__TANK__`(4), `@__MECH__`(5), `@__SHIP__`(6), `@__SUPPORT__`(7), `@__CORE__`(8), `@__T1__`..`@__T5__`(1..5), `@__SERPULO__`(1), `@__EREKIR__`(2), `@__EPS__`, `@__TILESIZE__`(8), `@__TICKS_PER_SECOND__`(60).\n",
            false
        ));

        return new KnowledgePack(
            packId,
            "mlogcopilot.kb.pack.logicsugar-blocks.title",
            "LogicSugar Encapsulated Blocks",
            "mlogcopilot.kb.pack.logicsugar-blocks.desc",
            "Preferred LogicSugar blocks: unitfor/unitbind/unitpool, structured if/for/while/switch, funcdef, printfmt, arrays.",
            true,
            true,
            KnowledgePack.SourceType.BUILTIN,
            entries
        );
    }

    private static KnowledgePack practicalPatterns(){
        String packId = "practical-patterns";
        List<KnowledgeEntry> entries = new ArrayList<>();

        entries.add(new KnowledgeEntry(
            packId,
            "unit-fleet-delivery",
            "Multi-unit item delivery & mining fleet (LogicSugar + Vanilla)",
            "Death-safe fleet controller that picks up items from core/source and delivers to target.",
            Arrays.asList("unit", "fleet", "delivery", "mining", "core", "itemTake", "itemDrop", "unitfor"),
            "# Pattern: Multi-Unit Item Delivery Fleet\n"
                + "## LogicSugar Version (Preferred when LogicSugar is enabled)\n"
                + "```mlog\n"
                + "sensor vx vault1 @x\n"
                + "sensor vy vault1 @y\n"
                + "unitfor 4 @flare u 0\n"
                + "    ulocate building core false 0 cx cy found core\n"
                + "    ifbegin found equal 0 0\n"
                + "        continue\n"
                + "    blockend\n"
                + "    sensor carried @unit @totalItems\n"
                + "    sensor cap @unit @itemCapacity\n"
                + "    ifbegin carried lessThan cap 0\n"
                + "        ucontrol approach cx cy 5 0 0\n"
                + "        ucontrol within cx cy 6 nearCore 0\n"
                + "        ifbegin nearCore notEqual 0 0\n"
                + "            ucontrol itemTake core @silicon cap 0 0\n"
                + "        blockend\n"
                + "    else\n"
                + "        ucontrol approach vx vy 5 0 0\n"
                + "        ucontrol within vx vy 6 nearDst 0\n"
                + "        ifbegin nearDst notEqual 0 0\n"
                + "            ucontrol itemDrop vault1 carried 0 0 0\n"
                + "        blockend\n"
                + "    blockend\n"
                + "blockend\n"
                + "```\n"
                + "## Vanilla Mlog Checklist\n"
                + "- Always compute unique `uid = floor(@thisx) * 1000 + floor(@thisy) + 1`.\n"
                + "- Check `strictEqual @unit null`, `sensor dead @unit @dead`, `sensor ctrl @unit @controlled`, and `sensor f @unit @flag`.\n"
                + "- If unit carries the wrong item (`sensor curItem @unit @firstItem`), drop it back to `core` before `itemTake`.\n",
            false
        ));

        entries.add(new KnowledgeEntry(
            packId,
            "reactor-safety",
            "Thorium & Impact Reactor safety interlock",
            "Prevents Thorium Reactor meltdown by monitoring cryofluid and heat across all linked reactors.",
            Arrays.asList("thorium", "reactor", "cryofluid", "heat", "safety", "links", "getlink", "control"),
            "# Pattern: Thorium Reactor Safety Interlock\n"
                + "Loop over all linked buildings (`@links`), check `sensor type b @type`, and disable any `@thorium-reactor` when `@cryofluid < 15` or `@heat > 0.05`.\n"
                + "```mlog\n"
                + "set i 0\n"
                + "loop:\n"
                + "jump done greaterThanEq i @links\n"
                + "getlink b i\n"
                + "sensor t b @type\n"
                + "jump next notEqual t @thorium-reactor\n"
                + "sensor cryo b @cryofluid\n"
                + "sensor heat b @heat\n"
                + "op greaterThanEq cryoOk cryo 15\n"
                + "op lessThanEq heatOk heat 0.05\n"
                + "op land safe cryoOk heatOk\n"
                + "control enabled b safe 0 0 0\n"
                + "next:\n"
                + "op add i i 1\n"
                + "jump loop always 0 0\n"
                + "done:\n"
                + "wait 0.1\n"
                + "```\n"
                + "Notes:\n"
                + "- Using `op land safe cryoOk heatOk` + `control enabled b safe` avoids branching and keeps per-reactor cost to ~8 instructions.\n"
                + "- For Impact Reactors, also check `@powerNetStored` and `@blast-compound`.\n",
            false
        ));

        entries.add(new KnowledgeEntry(
            packId,
            "display-hud-ring",
            "Logic Display HUD bar & Message board telemetry",
            "Clean draw/drawflush layout and non-flickering print/printflush telemetry.",
            Arrays.asList("display", "draw", "drawflush", "message", "print", "printflush", "hud", "bar"),
            "# Pattern: Display HUD & Message Telemetry\n"
                + "- Standard Logic Display is **80x80** pixels (`Large Logic Display` is **176x176**); origin `(0, 0)` is bottom-left.\n"
                + "- Always start each frame with `draw clear r g b 0 0 0` and end with `drawflush display1`.\n"
                + "- Clamp ratios to `[0, 1]` via `op max r ratio 0` and `op min r r 1` before multiplying by bar width.\n"
                + "- Batch all `print` lines and call `printflush message1` ONCE per update cycle (with `wait 0.25` to prevent flicker).\n",
            false
        ));

        return new KnowledgePack(
            packId,
            "mlogcopilot.kb.pack.practical-patterns.title",
            "Practical Mlog Patterns",
            "mlogcopilot.kb.pack.practical-patterns.desc",
            "Battle-tested recipes for unit fleets, thorium reactor safety, display HUDs, and logistics.",
            true,
            false,
            KnowledgePack.SourceType.BUILTIN,
            entries
        );
    }
}
