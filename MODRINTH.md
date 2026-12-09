# Logic Block / 逻辑方块

可编程红石电路系统：在图形化编辑器里搭门电路，封装成芯片，用线缆把芯片连成整机。
A programmable redstone circuit system: build gate circuits in a graphical editor, package them
into chips, and wire those chips together with multi-bit cables.

---

## 中文说明

### 组件

- **芯片封装台**：手持逻辑电路右键打开电路编辑器；编辑结果直接写回这块电路。`封装` 会把当前电路
  复制成一块新的逻辑电路放入背包。
- **逻辑电路**：既是可放置的方块，也是别的电路里的**黑盒芯片**。芯片内部细节默认隐藏，只保留端口名。
- **逻辑扳手**：潜行右键任意方块循环当前总线颜色；右键电路方块的面即涂色；潜行右键电路方块可带数据
  拾取；潜行右键线缆箱的面可切换该面角色（输入/输出/关闭）。
- **红石线缆**：10 种规格，分**有损**（4/8/16/32/128 位）与**无损**（1/2/4/8/32 位）。有损线缆每 2 格
  损失 1 点数值（可通过指令调整）；**只有单位无损线缆与 4 位有损线缆可以拐弯或分路**，其余必须接入
  线缆箱。
- **线缆箱**：转弯、分路、并线的枢纽。每面可设角色（输入/输出/关闭）、总线颜色、位宽（1/2/4/8/16/32/
  64/128）与起始位；面板顶部有通道图，一格代表 8 位，可直观看到每面占用哪几段。同区块内单 tick 完成。
- **晶振晶体**：初始 128 tick/次。两块晶体**合并**后周期相加（变慢），用**玻璃刀切割**则 -16 tick
  （变快，刀具会磨损）；最低 8 tick，最高 2048 tick。
- **晶振**：由晶振晶体装配而成，继承其周期，输出方波（前半个周期 15、后半 0）。背面需要**起振
  信号**：只要一个电源上升沿即可启动，同时把相位对齐到该沿——多台晶振因此可以同相工作。
- **玻璃刀**：切割晶振晶体的工具，64 次耐久。
- **信号中继器**：固定 1 tick 处理延迟。默认**自动**跟随来线位宽（直通保数据）；用扳手右键可在
  `自动→1→2→4→8→16→32→64→128 位`之间切换目标校准位数，按红石强度重新量化，把衰减过的信号顶回
  该段上限（例如 2 位下 13 → 15）。除背面（进线）外，其余五个面都能出线，因此可转向、分流与并线。
- **闪亮的红石粉**：红石 + 萤石粉无序合成 2 个。放置后是一块可导电的尘埃：来自真实电源为满强度，
  尘埃链每格损失 1 点；常亮亮度 10，满载时亮度 14。
- **液晶瓶**：在酿造台用**二级治疗药水 + 闪亮的红石粉**酿得；玻璃瓶不消耗（瓶子本身变成液晶瓶）。
  物品名为黄色（稀有度：罕见），提示为淡灰斜体「——原理不明，也许是魔法？」。

### 存储与状态

芯片内部**不做锁存**：门电路全部是组合逻辑，需要保存状态请使用寄存器 / 内存 / 磁盘等专门元件。
这样芯片方块无需记录内部时序状态，便于做单 tick 批量求值与后续性能优化。

### 编辑器

- 元件库：AND、OR、NOT、NAND、NOR、XOR、XNOR，以及输入/输出节点与芯片。
- 画布：拖动节点摆放；从输出引脚拖到输入引脚连线，**走线自动绕开其他元件本体**并保持直角；
  滚轮缩放、拖动空白平移、Delete 删除选中。
- 位序统一为**高位在左/在上**，引脚标注位号（如 `A 3`、`2`、`1`、`0`）。
- 调试面板：逐位切换输入，输出显示 `二进制 =数值 →强度`。
- 文件管理：`config/logicblock/circuits/*.logicblock`（JSON，与独立网页编辑器互通）。
- 内置芯片：AND Demo、Half Adder（半加器）、Full Adder（全加器）。

### 位宽与红石强度换算

| 位宽 | 输入（强度 → 数值） | 输出（数值 → 强度） |
| --- | --- | --- |
| 1 位 | 大于 0 记为 1 | 1 → 15，0 → 0 |
| 2 位 | 0-3 → 0，4-7 → 1，8-11 → 2，12-15 → 3 | 0 → 0，1 → 7，2 → 11，3 → 15 |
| 4 位 | 直接取 0-15 | 直接取 0-15 |

线缆按同一套映射承载更宽总线（最高 128 位），有损线缆按距离扣减数值。

### 兼容性

- Minecraft **1.21.1**，NeoForge **21.1.236 及以上**，Java 21。
- 逻辑扳手登记在公共标签 `#c:tools/wrench`；使用该标签或名称含 `wrench` 的第三方扳手
  （例如 Create 机械动力）潜行右键我们的电路方块也能带数据拆除。
- 线缆箱面板与电路编辑器共用同一套界面组件（配色、按钮、命中测试）。

### 合成

| 产物 | 配方 |
| --- | --- |
| 芯片封装台 | 望远镜 / 红石 / 剪刀 · 石头 / 铁锭 / 石头 · 木板 / 空 / 木板 |
| 逻辑电路（空） | 空 / 红石火把 / 空 · 中继器 / 红石块 / 比较器 · 石头 ×3 |
| 逻辑扳手 | 空 / 铁锭 / 空 · 铁锭 / 空 / 空 · 铁锭 / 空 / 空（另有左右镜像一张） |
| 线缆箱 | 铁锭 / 平滑石头 / 铁锭 · 平滑石头 / 空 / 平滑石头 · 铁锭 / 平滑石头 / 铁锭 → 8 个 |
| 4 位有损线缆 | 空 / 红石 / 空 · 红石 / 石头 / 红石 · 空 / 红石 / 空 → 4 个 |
| 8/16/32 位有损线缆 | 上一级线缆 / 红石 / 上一级线缆 · 红石 / 石头 / 红石 · 上一级线缆 / 红石 / 上一级线缆 → 4 个 |
| 128 位有损线路 | 空 / 32 位线缆 / 空 · 32 位线缆 / 金锭 / 32 位线缆 · 空 / 32 位线缆 / 空 → 1 个 |
| 单位无损线缆 | 空 / 红石 / 空 · 铜锭 / 石头 / 铜锭 · 空 / 红石 / 空 → 4 个 |
| 2/4/8 位无损线缆 | 上一级线缆 / 红石 / 上一级线缆 · 铜锭 / 石头 / 铜锭 · 上一级线缆 / 红石 / 上一级线缆 → 4 个 |
| 32 位无损线路 | 空 / 8 位无损线缆 / 空 · 8 位无损线缆 / 金锭 / 8 位无损线缆 · 空 / 8 位无损线缆 / 空 → 1 个 |
| 晶振晶体 | 紫水晶碎片十字排列（首格 128 tick/次） |
| 晶振晶体（合并） | 两块晶体 → 周期相加（自定义配方 `logicblock:period` mode=combine） |
| 晶振晶体（切割） | 晶体 + 玻璃刀 → 周期 -16，刀具耐久 -1（mode=cut；低于 8 tick 时不可切） |
| 晶振 | 晶体 + 红石 + 铜锭 ×2 + 石头 ×3 → 继承晶体周期（mode=copy） |
| 玻璃刀 | 空 / 空 / 钻石 · 空 / 木棍 / 铁锭 · 木棍 / 空 / 空 |
| 闪亮的红石粉 | 无序：红石 + 萤石粉 → 2 个 |
| 液晶瓶 | 酿造台：二级治疗药水 + 闪亮的红石粉（瓶子不消耗） |
| 信号中继器 | 无序一：线缆箱 ×2 + 逻辑电路（空） → 2 个 |
| 信号中继器 | 无序二：铁锭 + 平滑石头 + 逻辑电路（空） → 2 个 |

液晶配方链的设计依据：先由含胆甾醇的有机物（地狱疣 + 蜂蜜 + 萤石粉作氧化/掺杂源）制得**基材**，
再用铜面做**取向层**得到向列相前驱，最后夹入玻璃盒与金电极封装成可用液晶。

### 已知限制

- 纹理目前是占位图，后续会替换。
- 多人服务器的电路文件保存在服务器本地目录。
- 比 21.1.236 更旧的 NeoForge 未做验证，因此不声明兼容。

### 开源与反馈

采用 MIT 协议，源码：https://github.com/yuyifan0723/logicblock
问题反馈可在仓库提交 Issue。

---

## English

### Components

- **Chip Packaging Table**: hold a logic circuit and right-click to edit it; edits are written
  back into that circuit. `Chip` copies the current circuit into a new item.
- **Logic Circuit**: a placeable block and a black-box chip inside other circuits. Internals are
  hidden, port names stay visible.
- **Logic Wrench**: sneak + right-click any block to cycle the bus colour; right-click a circuit
  face to paint it; sneak + right-click a circuit to pick it up with data; sneak + right-click a
  cable box face to cycle its role.
- **Redstone Cable**: 10 specs, lossy (4/8/16/32/128 bit) and lossless (1/2/4/8/32 bit). Lossy
  runs lose one value point every 2 blocks (adjustable by command). Only the 1-bit lossless and
  the 4-bit lossy cable may bend or branch; everything else must terminate at a cable box.
- **Cable Box**: the junction hub for bends, splits and merges. Each face has a role, a bus
  colour, a lane width (1-128) and a lane offset; the panel shows a lane map where one cell is
  8 bits. Same-chunk traffic resolves within one tick.
- **Liquid crystal chain**: base → nematic precursor → liquid crystal, the material for display
  panels.

### State and storage

Chips contain **no latches**: gate circuits are purely combinational. Use registers, memory or
disks for state, which keeps chip blocks stateless and makes single-tick batch evaluation and
later optimisations straightforward.

### Editor

- Palette: AND, OR, NOT, NAND, NOR, XOR, XNOR, input/output nodes and chips.
- Canvas: drag nodes; drag from an output pin to an input pin to wire - routing now **bends
  around component bodies** and stays orthogonal; scroll to zoom, drag empty space to pan,
  Delete removes the selection.
- Bit order is most-significant-first (left/top), pins are labelled with their bit index.
- Simulation panel: toggle input bits; outputs read `binary =value ->strength`.
- File manager: `config/logicblock/circuits/*.logicblock` (JSON, interchangeable with the
  standalone web editor).
- Built-in chips: AND Demo, Half Adder, Full Adder.

### Compatibility

- Minecraft **1.21.1**, NeoForge **21.1.236 or newer**, Java 21.
- The wrench is registered under `#c:tools/wrench`; third-party wrenches using that tag or an id
  containing `wrench` (e.g. Create) can also pick up circuit blocks with their data.
- The cable box panel reuses the editor's UI kit (colours, buttons, hit testing).

### License and feedback

MIT licensed. Source: https://github.com/yuyifan0723/logicblock
Please open an issue for bugs or suggestions.
