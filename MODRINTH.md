# Logic Block / 逻辑方块

可编程红石电路系统：在图形化编辑器里搭门电路，封装成芯片，再放置成方块运行。
A programmable redstone circuit system: build gate circuits in a graphical editor, package them
into chips, then place them as blocks that run in-world.

---

## 中文说明

### 它能做什么

- **芯片封装台**：手持逻辑电路右键打开电路编辑器；编辑结果直接写回这块电路。
- **逻辑电路**：既是可放置的方块，也是别的电路里的**黑盒芯片**。芯片内部细节默认隐藏，只保留端口名，避免引脚不明。
- **逻辑扳手**：潜行右键任意方块循环当前总线颜色；右键电路方块的面即把该面涂成当前颜色；潜行右键电路方块可连同电路数据一起拾取回背包。
- **1 tick 完成运算**：采用拉取式（pull-based）信号模型，输出缓存在方块实体里，邻居同 tick 就能读到新值，没有原版逐格衰减延迟。

### 编辑器功能

- 元件库：与门 AND、或门 OR、非门 NOT、与非 NAND、或非 NOR、异或 XOR、同或 XNOR、SR 锁存器，以及输入/输出节点。
- 画布：拖动节点摆放、从输出引脚拖到输入引脚连线（直角走线）、滚轮缩放、拖动空白平移、Delete 删除选中。
- 调试面板：逐位切换输入电平，实时显示输出的二进制、数值与红石强度；图例为「高位在左 · =数值 →强度」。
- 端口宽度：1 位 / 2 位 / 4 位，多位端口会标出位号（3 2 1 0），高位在上/在左。
- 文件管理：保存与加载 `.logicblock` 电路文件，目录为 `config/logicblock/circuits/`。
- 内置芯片：AND Demo、Half Adder（半加器）、Full Adder（全加器）。

### 信号与位宽换算

| 位宽 | 输入（红石强度 → 数值） | 输出（数值 → 红石强度） |
| --- | --- | --- |
| 1 位 | 大于 0 记为 1 | 1 → 15，0 → 0 |
| 2 位 | 0-3 → 0，4-7 → 1，8-11 → 2，12-15 → 3 | 0 → 0，1 → 7，2 → 11，3 → 15 |
| 4 位 | 直接取 0-15 | 直接取 0-15 |

门电路本身是**单比特**的，多位总线需要按位摆放多个门（与网页版编辑器一致）。

### 颜色总线

方块每个面可以涂成 6 种颜色之一。某个面涂成与输入节点相同的颜色，该面就读入这个端口；
涂成与输出节点相同的颜色，该面就输出这个端口。一个端口可以绑定多个面。

### 兼容性

- Minecraft **1.21.1**，NeoForge **21.1.236 及以上**，Java 21。
- 逻辑扳手已登记到公共标签 `#c:tools/wrench`；其他模组的扳手若使用该标签或名称含 `wrench`
  （例如 Create 机械动力的扳手），潜行右键我们的电路方块同样可以带数据拆除。
- 电路文件 `.logicblock` 为 JSON 格式，与独立的网页版电路编辑器格式互通。

### 合成

| 产物 | 配方（3×3，从上到下、从左到右） |
| --- | --- |
| 芯片封装台 | 望远镜 / 红石 / 剪刀 · 石头 / 铁锭 / 石头 · 木板 / 空 / 木板 |
| 逻辑电路（空） | 空 / 红石火把 / 空 · 中继器 / 红石块 / 比较器 · 石头 / 石头 / 石头 |
| 逻辑扳手 | 空 / 铁锭 / 空 · 铁锭 / 空 / 空 · 铁锭 / 空 / 空（另有左右镜像配方一张） |

### 已知限制

- 纹理目前是占位图，后续会替换。
- 多人服务器的电路文件保存在服务器本地目录。
- 比 21.1.236 更旧的 NeoForge 未做验证，因此不声明兼容。

### 开源与反馈

采用 MIT 协议，源码：https://github.com/yuyifan0723/logicblock
问题反馈可在仓库提交 Issue。

---

## English

### What it does

- **Chip Packaging Table**: hold a logic circuit and right-click the table to open the circuit
  editor. Your edits are written straight back into that circuit.
- **Logic Circuit**: both a placeable block and a **black-box chip** inside other circuits.
  Chip internals stay hidden while port names are preserved, so pins are never ambiguous.
- **Logic Wrench**: sneak + right-click any block to cycle the active bus color; right-click a
  circuit face to paint it; sneak + right-click a circuit block to pick it up with its data.
- **Single-tick evaluation**: a pull-based signal model with cached outputs, so neighbours read
  the new value in the same tick. No vanilla per-dust decay delay.

### Editor

- Component palette: AND, OR, NOT, NAND, NOR, XOR, XNOR, SR latch, plus input and output nodes.
- Canvas: drag nodes, drag from an output pin to an input pin to wire (right-angle routing),
  scroll to zoom, drag empty space to pan, Delete removes the selection.
- Simulation panel: toggle each input bit and watch outputs as binary, value and redstone
  strength. Legend: MSB left, `= value`, `-> strength`.
- Port widths of 1, 2 or 4 bits, with bit indices labelled (3 2 1 0), most significant first.
- File manager: save and load `.logicblock` circuit files under `config/logicblock/circuits/`.
- Built-in chips: AND Demo, Half Adder, Full Adder.

### Signal mapping

| Width | Input (strength to value) | Output (value to strength) |
| --- | --- | --- |
| 1 bit | any strength above 0 counts as 1 | 1 -> 15, 0 -> 0 |
| 2 bit | 0-3 -> 0, 4-7 -> 1, 8-11 -> 2, 12-15 -> 3 | 0 -> 0, 1 -> 7, 2 -> 11, 3 -> 15 |
| 4 bit | raw 0-15 | raw 0-15 |

Gates themselves are single-bit, so a multi-bit bus needs one gate per bit (same as the
standalone web editor).

### Colors as buses

Each block face can be painted with one of six colors. A face painted like an input node reads
that port; a face painted like an output node emits it. One port may be bound to several faces.

### Compatibility

- Minecraft **1.21.1**, NeoForge **21.1.236 or newer**, Java 21.
- The Logic Wrench is registered under the common `#c:tools/wrench` tag. Wrenches from other
  mods that use that tag or have `wrench` in their id (for example Create) can also pick up our
  circuit blocks with their data intact when sneaking.
- `.logicblock` files are JSON and interchangeable with the standalone web circuit editor.

### Crafting

| Result | 3x3 pattern, top-left to bottom-right |
| --- | --- |
| Chip Packaging Table | telescope / redstone / shears - stone / iron ingot / stone - planks / empty / planks |
| Logic Circuit (empty) | empty / redstone torch / empty - repeater / block of redstone / comparator - stone / stone / stone |
| Logic Wrench | empty / iron / empty - iron / empty / empty - iron / empty / empty (plus a mirrored recipe) |

### Known limitations

- Textures are placeholders for now and will be replaced.
- On multiplayer servers, circuit files are stored in the server's own config directory.
- NeoForge builds older than 21.1.236 are untested, so they are not declared compatible.

### License and feedback

MIT licensed. Source: https://github.com/yuyifan0723/logicblock
Please open an issue on the repository for bugs or suggestions.
