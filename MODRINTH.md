# Logic Block / 逻辑方块

可编程红石电路系统：在图形化编辑器里搭门电路，封装成芯片，用线缆把芯片连成整机——一路做到寄存器、
内存、固态硬盘与屏幕墙。
A programmable redstone circuit system: build gate circuits in a graphical editor, package them into
chips and wire those chips together with multi-bit cables - all the way out to registers, RAM, solid
state disks and a wall of screens.

---

## 中文说明

### 组件

- **芯片封装台**：手持逻辑电路右键打开电路编辑器；编辑结果直接写回这块电路。`封装` 会把当前电路
  复制成一块新的逻辑电路放入背包。
- **逻辑电路**：既是可放置的方块，也是别的电路里的**黑盒芯片**。芯片内部细节默认隐藏，只保留端口名。
- **逻辑扳手**：潜行右键任意方块循环当前总线颜色；右键电路方块的面即涂色；潜行右键电路方块可带数据
  拾取；潜行右键线缆箱的面可切换该面角色（输入/输出/关闭）。
- **红石线缆**：10 种规格，分**有损**（4/8/16/32/128 位）与**无损**（1/2/4/8/32 位）。有损线缆每 2 格
  损失 1 点数值（可通过指令调整）；**单位无损线缆、4 位有损线缆与高通量线缆可以拐弯或分路**；其余红石宽度不能拐弯，但**照样能紧贴着放**——只是信号不会替它转弯，每个面是否接通都写进方块状态（F3 可查）。要改宽度或分路仍需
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
- **高通量线缆**：无损、可承载**地址**的宽总线。存储设备只有接在它上面才会被终端与控制器看到；普通
  定宽线缆仍然只是信号通道，不会被当成共享内存。
- **移位寄存器**：面向处理器的**显存**。上行 64 位发命令、下行 64 位取结果，同一 tick 双向流水；
  内部 32 个 64 位槽，READ / WRITE / SHIFT 立即执行（20 Hz），LOAD / STORE 只排请求，由后台 DMA 每
  4 tick 与内存集做一次 32 位事务，从而把 20 Hz 前端与 5 Hz 后端解耦。移位支持逻辑/算术/循环，
  一次 64 位以内一个 tick 完成。
- **内存集**：最多 4 根内存条，共用一条 32 位复用总线（24 位地址 + 读写命令 + 数据相位），**最高
  5 Hz**，读操作流水化以便寄存器一次挂多个请求。写入分整字与**按位掩码**两种，后者多用一拍传掩码，
  于是不必先读回就能只改一个位。
- **内存条 / 内存颗粒 / 陶瓷电容**：陶瓷电容 → 内存颗粒 → 内存条（默认 16 KB，可用指令调到 1 KB–4 MB）
  → 内存集。内容按 1024 字节分页写入服务端文件，**没碰过的页不落盘**，所以再大的地址空间也不会吃穿堆。
- **闪存颗粒 / 存储单元 / 固态磁盘 / 磁盘架**：见「存储体系」。磁盘架有 8 个盘位，带 HEX 查看与逐字节
  编辑、格式化、翻页；它还能把当前页**送进**出面上的寄存器或内存集（一次一页，也可按节拍连送并循环），
  于是磁盘变成「录像带」而不是显存。
- **屏幕**：每块 16×16 像素，可拼成一面墙（一台输出控制器最多带 16 块，绑定半径 10 格）。显示内容由
  预设解码器给出，玩家不需要自己写渲染器。
- **输出控制器 / 输入控制器**：把总线跨过 10 格空隙接到对端设备；输出侧还负责选择「给屏幕看哪一段
  数据」。输入侧多一个「来源」按钮，可以在总线和**原版物品**之间切换：数模式把最近的掉落物数量当作数字发出去，
  文字模式把该物品的标识写进捕获区，屏幕就能显出它的名字。
- **键盘 / 鼠标**：右键进入输入、左 Shift 退出，按键按一张默认的键位-信号映射表发往输入控制器，
  绑定半径 10 格。
- **终端**：从本机选一个文件上传到服务端（默认上限 16 MB，可指令调整，1 MB–1024 MB），支持流式与
  非流式；默认上传结束或被中断后服务端临时文件即删除，要长期保存就用线缆写进磁盘。关掉“用完即删”这一
  开关后，文件会留在终端里，紧挨着它摆放的输出管理器可以直接把它投到屏幕上；这份留档要占服务端的
  磁盘预算，预算用满就只落盘、不留副本，并在终端上记一次拒绝。
- **便携显微镜**：戴在头盔槽（或手持）后，屏幕左下角出现被准星所指机器的实时读数与排错提示。

### 存储与状态

芯片内部**不做锁存**：门电路全部是组合逻辑，需要保存状态请使用寄存器 / 内存 / 磁盘等专门元件。
这样芯片方块无需记录内部时序状态，便于做单 tick 批量求值与后续性能优化。

磁盘按闪存等级建模，越便宜越不耐用：MLC（1 位无损线缆合成）32000 次擦写、SLC（2 位）16000 次、
TLC（4 位）8000 次、QLC（8 位）4000 次。写满寿命之后，**每次写有 0.05% 概率让某一页的损坏加一级**
（最多 8 级）；损坏越深，读回偏差的概率越高、一次翻掉的位也越多——不是整页归零，而是零星几个字节悄悄
变化，与真实坏块一致。页可以逐页查看与修补；每页都坏到不可用时磁盘判定报废，并解锁对应成就。
磁盘本身有超级块、FAT、目录页与查找表，使用前需格式化。盘片还可切成最多 4 个具名分区（记录在超级块里）：
写进某个分区的文件不会越过边界去占邻居的簇，写失败会把已经占下的簇交还，装有文件的分区不允许删除，
而在没有分区表的旧镜像上仍然按整盘一块使用。

### 输入输出与显示

一帧 16×16 的真彩画面就要 6144 位，实时把画面算出来再传过去并不现实。所以显示侧走的是**地址**而不是
带宽：谁算好像素谁写进共享存储，屏幕按自己的节拍去读那一段。

- 打开输出控制器的面板时，它会**自己去搜索**接在高通量线缆上的存储设备，并列出可绑的数据源。
- 内存与寄存器**按地址框选**：在 HEX 视图里点一个字节定起点、再点一个定终点，同时选定该存储的标识与
  字节序（这部分对应现实里的显存，多数情况下应当选寄存器）。
- 磁盘**不作为动态加载点**：从磁盘架取数据就是**选页**，避免把又慢又会磨损的块设备当显存反复读。
- 内容类型自动判定：我们自己的终端与运算集群写出的数据带 20 字节头（宽 / 高 / 帧数 / 帧跨距 / 是否
  真彩），因此播放视频不必人手填分辨率；没有标记的数据用两条一行的启发式判文本还是图片（比例只按真正写过的字节算，所以终端往空页里写一行状态也认得出是文本）。判错可以改：
  类型按钮在 `自动 → 文本 → 图片 → 视频` 间循环，文字另有 UTF-8 / 单字节两档。
- 预设解码三档：`INDEX4`（一像素一个 nibble，直接对应 16 色）、`RGB565`（两字节一像素，落到面板时量化
  到最近色）、`TEXT`（内置 6×8 点阵字模，UTF-8 解码，覆盖 Latin-1；遇到断字或未知码位画空心方块而不是
  静默丢字）。
- 屏幕可以拼接：一台输出控制器给整面墙当「显卡」，每块面板按自己在墙上的位置切走属于它的那 16×16。
- 多台计算集群可以并行算同一帧的不同部分，结果都写进共享存储，最后由一个输出控制器收敛上屏。
- 输入方向是反过来的：输入控制器上每按一下「写入」就换一台它在高通量线缆上看得见的存储设备
  （绕完一圈即关闭写入）。之后每个进来的总线字按 8 字节顺序写进那段区域，游标往前走而不是
  反复盖同一处，写满即停而不去覆盖已有内容；旁边的内存集会被告知丢掉旧缓存，所以面板显示的
  是真正写进去的东西。
- 输入控制器的来源按钮三档轮转：总线 → 数 → 文字。数与文字读的是 10 格欧式半径内最近的掉落物，
  被捡走就自动换下一个，没有东西可读时数为 0。读取过程不问物品出自哪个模组（判据用我们自己命名空间的
  方块物品验过），所以说明里「也可以是机械动力内的某些物品」这一条现在就成立，不必依赖 Create。

### 编辑器

- 元件库：AND、OR、NOT、NAND、NOR、XOR、XNOR，输入/输出节点与芯片，以及每份设计**自带且不可删除的
  存储芯片**（8 位，端口 d/ld/clk/q）——想要时序行为，就在存储芯片外面自己接门电路编程。
- 画布：拖动节点摆放；从输出引脚拖到输入引脚连线，**走线自动绕开其他元件本体**并保持直角；
  **多选引脚后按顺序一次接入等量的目标引脚**（一次拉一排线）；滚轮缩放、拖动空白平移、Delete 删除选中。
- 位序统一为**高位在左/在上**，引脚标注位号（如 `A 3`、`2`、`1`、`0`）。
- 调试面板：逐位切换输入，输出显示 `二进制 =数值 →强度`；时钟可分频、暂停、单步，总线时序问题就靠它。
- 每份保存下来的设计带 **UUID**，`/logicblock chip` 可按 UUID 或名称查看、以只读电路图打开、删除。
- 文件管理：`config/logicblock/circuits/*.logicblock`（JSON，与独立网页编辑器互通）。
- 内置芯片：AND Demo、Half Adder（半加器）、Full Adder（全加器）、Decoder 2to4（2-4 译码器）。
- **真值表识别**：把设计压成输入输出真值表（端口按名字排序），所以手绘的加法器会被认出来是半加器；
  认出来不只是一个标签——当它作为芯片嵌进别的设计时按闭式直接算，不再逐门迭代。

### 位宽与红石强度换算

| 位宽 | 输入（强度 → 数值） | 输出（数值 → 强度） |
| --- | --- | --- |
| 1 位 | 大于 0 记为 1 | 1 → 15，0 → 0 |
| 2 位 | 0-3 → 0，4-7 → 1，8-11 → 2，12-15 → 3 | 0 → 0，1 → 7，2 → 11，3 → 15 |
| 4 位 | 直接取 0-15 | 直接取 0-15 |

线缆按同一套映射承载更宽总线（最高 128 位），有损线缆按距离扣减数值。

磁盘架与内存集还支持**用门电路自定义输入输出语义**：手持一块逻辑电路按下面板上的按钮即可把这份设计
烧进机器（物品不会被消耗，因为这是配置而不是原料）。之后总线上的字先按端口顺序送进这份电路，再由它的
输出来决定机器怎么处理——于是「第 0 位表示第 2 页」这种约定不必改代码就能定下来。没编程的机器照常直接
解读原始字，所以空手放置也能立刻用。

### 指令

`/logicblock <类别> <动作> [参数]`，需要 OP 权限（等级 2）：

- `cable loss <每损失 1 点所需格数>`：默认 2 格，改的是全局衰减规则。
- `storage registerCapacity | stickSize | diskSize | heapMemory | virtualMemory | terminalUpload`：
  寄存器容量（默认 2048 位）、内存条大小（默认 16 KB）、单盘大小（默认 4 MB）、堆内存与虚拟内存上限、
  终端上传上限。
- `disk list | info | view | unused | delete`：列出服务端所有磁盘镜像、看容量与损坏、以 HEX 打开某盘、
  列出长期未使用的盘、按 UUID 删除。聊天栏里的 UUID 可点击，点了就是补全好的删除指令。
- `chip list | info | view | unused | delete`：对象换成保存下来的电路设计，每一条都可以用 UUID 或设计名寻址
  （带空格的名字在补全时自动加引号），其中 `view` 以只读电路图打开；「长期未使用」那张表的点击补全的是删除指令。
- UUID 与名称都支持 Tab 补全。

### 成就

共 18 个，沿「封装机 → 电路 → 线缆箱 → 中继器 → 时钟 → 寄存器 → 内存 → 磁盘 → 控制器 → 显微镜」推进。
其中七条属于彩蛋或挑战：用 QLC 颗粒装出一块盘（**老板，你这磁盘不对吧？**，隐藏成就）、拿到一块完全
损坏的盘（**西 数 红 盘**，挑战成就）、把设计存成已知的门电路（**这不就是个加法器**，挑战成就）、给存储
机器烧入门电路程序（**这不就是块 PLC**，挑战成就）、让一台控制器同时驱动两块以上屏幕（**自成一面
墙**）、通过终端把本机文件写进磁盘（**界外的字节**），以及把自己的汇编测试程序跑对（**通用计算机**，
挑战成就）。

测试程序的指令集由本模组自定（说明.md 把这块留给实现者）：三条字节一指令（操作码、a、b）、四个 8 位
寄存器、256 字节代码与数据共用、九种操作码（HLT/LOADI/MOV/ADD/SUB/JZ/JMP/LOAD/STORE）、跳转按字节
地址、4096 步封顶。`/logicblock computer program` 打印测试程序的十六进制；`/logicblock computer run
<内存镜像>` 从玩家自己填好的镜像里取字节运行 —— 靠终端上传、磁盘架泵页或内存 HEX 面板都行 ——
只有答案格算出 55 才授予成就。

### 显微镜与排错

准星所指的机器会给出读数：电路的名称 / UUID / 节点与连线数 / 每面颜色与实时值；线缆的位宽、是否有损、
驱动端实际说了多少位、离驱动第几格；寄存器的 DMA 队列与时钟分频；磁盘架的坏页数；终端的上传进度，
以及它为显示设备留着的那个文件；输入控制器的来源（总线／在数哪个物品）与已送出的字数。
告警才是戴它的理由：位数超出线缆会被报「截断」，有损线路吃掉整条通道会被报「已断」，寄存器 DMA 没排空、
盘上有坏页也都会提示。这些数字来自求解器同一次遍历，不是另开一轮搜索。

### 兼容性

- Minecraft **1.21.1**，NeoForge **21.1.236 及以上**，Java 21。
- 逻辑扳手登记在公共标签 `#c:tools/wrench`；使用该标签或名称含 `wrench` 的第三方扳手
  （例如 Create 机械动力）潜行右键我们的电路方块也能带数据拆除。
- 线缆箱面板与电路编辑器共用同一套界面组件（配色、按钮、命中测试）。
- 与机械动力（Create）相关的联动全部**可选**：显微镜与工程师护目镜 / 飞行员护目镜的合成读标签
  `#logicblock:goggles`、`#logicblock:aviation_goggles`，配方带 `mod_loaded` 条件，没装 Create 时
  整条配方自动消失且不会报错。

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
| 高通量线缆 | 32 位无损 / 金锭 / 32 位无损 · 铜锭 / **液晶瓶** / 铜锭 · 32 位无损 / 金锭 / 32 位无损 → 2 个（要酿造过的液晶，生存里不再能直接拿到） |
| 闪存颗粒 | 空 / 红石 / 空 · 红石 / 红石中继器 / 红石 · 1·2·4·8 位无损线缆 + 逻辑电路（空） + 同级线缆 → 分别 1/2/4/8 个，对应 MLC/SLC/TLC/QLC |
| 存储单元 | 3×3 同种闪存颗粒，中心红石（不同等级不可混用） |
| 固态磁盘 | 铁锭 / 存储单元 / 铁锭 · 存储单元 / 逻辑电路 / 存储单元 · 铁锭 / 存储单元 / 铁锭 → 1 个 |
| 磁盘架 | 铁锭 / 高通量线缆 / 铁锭 · 铜锭 / 逻辑电路（空） / 铜锭 · 铁锭 / 高通量线缆 / 铁锭 → 1 个 |
| 陶瓷电容 | 铜锭 ×3 / 陶瓦 ×3 / 平滑石头 ×3 → 48 个 |
| 内存颗粒 | 3×3 陶瓷电容，中心逻辑电路（空） → 1 个 |
| 内存条 | 内存颗粒 ×6 + 铜锭 ×3 → 1 个 |
| 内存集 | 铁锭 / 32 位无损线缆 / 铁锭 · 内存条 / 逻辑电路（空） / 内存条 · 铁锭 / 32 位无损线缆 / 铁锭 → 1 个 |
| 移位寄存器 | 空 / 红石 / 空 · 红石 / 红石中继器 / 红石 · 粘性活塞 / 逻辑电路（空） / 粘性活塞 → 1 个 |
| 键盘 | 石质按钮 ×5 + 铁锭 |
| 鼠标 | 石质按钮 ×2 + 铁锭 + 红石 |
| 输入控制器 | 校频幽匿感测体 · 铁锭 / 逻辑电路（空） / 铁锭 · 红石 / 高通量线缆 / 红石 → 1 个 |
| 屏幕 | 红 / 绿 / 蓝染料 · 液晶瓶 · 红石灯 → 1 个 |
| 输出控制器 | 铁锭 / 红石 / 铁锭 · 内存条 / 逻辑电路（空） / 屏幕 · 铁锭 / 高通量线缆 / 铁锭 → 1 个 |
| 终端 | 铁锭 / 高通量线缆 / 铁锭 · 内存条 / 逻辑电路 / 屏幕 · 铁锭 / 末影之眼 / 铁锭 → 1 个 |
| 便携显微镜 | 无序：望远镜 → 1 个 |
| 显微镜护目镜 | 需装 Create：工程师护目镜 + 便携显微镜（飞行护目镜另有其一） |

液晶配方链的设计依据：先由含胆甾醇的有机物（地狱疣 + 蜂蜜 + 萤石粉作氧化/掺杂源）制得**基材**，
再用铜面做**取向层**得到向列相前驱，最后夹入玻璃盒与金电极封装成可用液晶。

### 性能

- 需要单 tick 跑完的组合逻辑会被编译成按 long 打包的位向量（一路信号占一位），不再每轮给每个端口新建
  数组，也不再靠把整个状态格式化成字符串来判断是否收敛。
- 网络求解与设备发现按 epoch 缓存：只有改线缆或改盘内容时才重算，其余时候复用上次结果；单次求解有节点
  预算，落在弱加载 / 未加载区块里的线缆既不算也不被拉数据。
- 内存与磁盘都是稀疏分页落盘，未使用的页不占空间；所有查看窗口固定 256 字节，位宽再大也吃不穿堆。

### 已知限制

- 纹理目前是占位图，后续会替换。
- 多人服务器的电路、内存与磁盘文件保存在服务端本地目录。
- 比 21.1.236 更旧的 NeoForge 未做验证，因此不声明兼容。
- Create 的两处机器级联动做成**可选编译层**：`src/compat/java` 只在 `libs/create-1.21.1-6.0.10.jar` 存在时
  才进构建（`./gradlew fetchCreate` 按钉死的 sha1 取该文件），核心只用一次反射够到它，未装 Create 时一律不加载。
  磨盘把晶体周期减 4 tick——Create 的磨盘会把匹配到的配方强转成它自己的 `MillingRecipe`，且配方 JSON 无法按输入
  NBT 推导输出，因此必须自带序列化器；晶体其余的数据原样保留。显示链接器可直接向输出管理器取已解码文本，
  按操作员选的编码给行，图片则不给文本而不是糊一屏乱码。
- 两处都**两端实测**：普通构建（不含兼容层）251 条判据全绿，且三张 Create 专用资源与兼容序列化器确认不存在；
  `./gradlew runGameTestServer -PwithCreate` 让 Create 6.0.10 连同它自带的 Flywheel 1.0.6、Ponder 1.0.82 一起载入，
  254 条全绿——磨盘配方是照磨石自己的取法走一遍：`AllRecipeTypes.MILLING` 查到、强转成 `MillingRecipe`、
  `matches` 通过、加工时长读得到、`rollResults` 把 256 转成 252（已到下限者拒绝匹配）；
  显示链接器取到的确实是我们自己的显示源。没去真开一台磨石，因为测试模板里的磨石不接动力网转速为 0，
  而旋转是 Create 自己测过的代码。
- 兼容层与主文件**必须分开出包**：NeoForge 会用反射列举模组 jar 里的每个类（收集 gametest 与事件处理器），
  只要类签名提到 Create 的类型就会在未装 Create 时抛 NoClassDefFoundError。所以 `-PwithCreate` 一个开关同时决定
  「编译 src/compat/java」与「把 Create 放进运行 classpath」，普通构建的 jar 里没有任何 Create 引用。
- 「通用计算机」成就已实现：指令集由本模组自定（说明.md 把这块留给实现者），三条字节一指令、四个 8 位
  寄存器、256 字节代码与数据共用、九种操作码、跳转按字节地址、4096 步封顶。`/logicblock computer program`
  打印测试程序的十六进制，`/logicblock computer run <内存镜像>` 从玩家自己填好的镜像里取字节运行，
  答案格等于 55 才授予成就。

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
  the 4-bit lossy cable and the high throughput data bus may bend or branch. The other redstone widths still
  sit happily beside anything - they simply do not carry the word around a corner, the way a rail does not turn
  by itself - and each face records in the block state whether it is joined, which F3 shows.
- **Cable Box**: the junction hub for bends, splits and merges. Each face has a role, a bus
  colour, a lane width (1-128) and a lane offset; the panel shows a lane map where one cell is
  8 bits. Same-chunk traffic resolves within one tick.
- **Liquid crystal chain**: base → nematic precursor → liquid crystal, the material for display
  panels.
- **High throughput cable**: the lossless wide bus that also carries **addresses**. It is no longer a direct
  survival craft: the core is a brewed liquid crystal and one bench run yields two, so the bus arrives with the
  display chain rather than with gold and redstone. Storage devices are
  visible to terminals and controllers only when they hang off it; a fixed width cable stays a signal
  path rather than a shared memory.
- **Shift register**: the processor-facing **video memory**. 64 bits uplink for commands, 64 bits
  downlink for results, pipelined in the same tick. Internally 32 slots of 64 bits where READ, WRITE and
  SHIFT execute immediately at 20 Hz, while LOAD and STORE only queue a request that a background DMA
  services as one 32-bit transaction every 4 ticks, which is what decouples the fast front end from the
  5 Hz main memory. Shifts are logical, arithmetic or rotate, up to 64 bits in one tick.
- **Memory bank**: up to 4 sticks behind one 32-bit multiplexed bus (24 address bits plus a write
  phase), at most **5 Hz**, with pipelined reads so a register can keep several requests in flight. A
  write is either a whole word or a bit mask, which costs one extra cycle and saves having to read the
  word back before changing a single bit.
- **Memory stick / die / ceramic capacitor**: capacitors make dies, dies make sticks (16 KB by default,
  1 KB to 4 MB by command), sticks make a bank. Contents live in 1024-byte pages in server-side files
  and **untouched pages are never written**, so a large address space does not eat the Java heap.
- **Disk rack**: eight bays with a hex view, byte editing, formatting and page stepping. It can
  **ship** the page it is showing into the register or bank on its output face, once or on a paced pump
  that steps through a clip and loops, which makes a disk a tape rather than a frame buffer.
- **Screen**: 16 by 16 pixels per panel, tileable into a wall (one output controller drives up to 16
  panels within 10 blocks). Content comes from preset decoders, so nobody has to write a renderer.
- **Output / input controller**: carries the bus across the ten block gap; the output side also chooses
  which region of storage the wall displays. The input side has a source button as well: instead of its wire
  it can read a vanilla item drop, as a number or as a text label.
- **Keyboard / mouse**: right-click to grab input, left Shift to release; keys map through a default
  key-to-signal table onto the input controller within 10 blocks.
- **Terminal**: uploads a file from your own machine to the server (16 MB by default, 1 MB to 1024 MB by
  command), streaming or all at once. The server copy is deleted when the stream ends or is cancelled,
  so anything worth keeping goes to a disk over the bus. Turning delete after use off leaves the file in
  the terminal instead, where an output controller standing next to it can put it on a wall.
- **Portable microscope**: worn in the helmet slot (or simply held) it draws a live readout of whatever
  the crosshair is on, together with the warnings that make debugging bearable.

### State and storage

Chips contain **no latches**: gate circuits are purely combinational. Use registers, memory or
disks for state, which keeps chip blocks stateless and makes single-tick batch evaluation and
later optimisations straightforward.

Disks are modelled as flash, where the cheap cells wear out first: MLC (crafted from 1-bit lossless
cable) lasts 32000 writes, SLC 16000, TLC 8000 and QLC 4000. Past the budget, **every write has a 0.05%
chance of deepening one page's damage by one level** (up to 8). The deeper the damage, the higher the
chance a read is wrong and the more bits it flips, so a failing drive returns a few quietly changed
bytes rather than a zeroed page, which is what real bad blocks do. Pages can be inspected and repaired
one at a time; a drive whose every page is dead is beyond saving and unlocks the matching trophy. A disk
carries a superblock, an allocation table, a directory and a lookup table, and has to be formatted
first. It can also be carved into up to four named partitions recorded in the superblock: a file written
into one cannot allocate past its edge, a write that runs out of room gives back what it claimed, an
extent holding a file cannot be removed, and an image without a table still reports one whole disk
extent so it stays usable.

### Input, output and displays

A 16 by 16 frame at true colour is 6144 bits, so pushing a freshly computed picture to a panel every
frame is not feasible. The display side runs on **addresses**, not bandwidth: whoever computes the
pixels writes them into shared storage, and each screen reads its own slice on its own clock.

- Opening an output controller's panel **searches** the wide bus and lists what may be displayed.
- Memory and registers are **boxed by address**: click a byte for the start, another for the end, and
  pick the device and its byte order in the hex view. This is video memory, so a register is usually the
  right choice.
- A disk is **never a loading point**: from a rack you select a **page**, which keeps a slow, worn, block
  oriented device out of the per-frame path.
- A terminal asked to **keep** its upload is the third source: the retained file reads back in either upload
  mode and stops being advertised the moment the terminal lets go of it. Keeping one is charged against the
  server's disk budget, so it cannot be used to fill the machine one file at a time.
- The input controller's source button cycles bus, count, text. Count and text read the nearest vanilla item
  drop within the binding range - count as a number, text as the item's identifier written into the capture
  region, which is what lets a screen spell out what a machine just made. A picked up drop is replaced by the
  next one in reach and empty air reads as zero.
- The content type is detected: data written by our own terminal or compute cluster carries a 20-byte
  header (width, height, frame count, frame stride, colour flag), so video plays without typing a
  resolution, and untagged bytes fall back to two one-line heuristics for text versus picture, where
  the text ratio is taken over the bytes that were actually written so a status line in an otherwise
  empty page still counts as text. A wrong
  guess is overridable: the type button cycles auto, text, picture, video, and text has UTF-8 or
  one-byte mode.
- Three preset decoders: `INDEX4` (a nibble per pixel, straight into the 16 colour palette), `RGB565`
  (two bytes per pixel, quantised to the nearest palette entry at the panel) and `TEXT` (a built-in
  6 by 8 glyph atlas, UTF-8 decoded, Latin-1 covered, drawing a hollow box for a cut or unknown code
  point instead of silently dropping it).
- Screens tile: one output controller is the graphics card for a whole wall, and each panel cuts the
  16 by 16 slice that is its own. Several compute clusters can produce parts of one frame in parallel
  and converge on that controller.
- Input runs the same idea backwards: the capture button on an input controller steps through the storage
  devices the wide bus shows it, and a full turn switches capturing off. Each incoming bus word is then
  logged eight bytes at a time with the cursor walking forward rather than stamping one place, and a full
  region stops instead of overwriting what is stored. A nearby bank is told to drop the pages it had
  cached, so the panel shows what was actually written.

### Editor

- Palette: AND, OR, NOT, NAND, NOR, XOR, XNOR, input/output nodes and chips, plus the **undeletable
  memory cell** every design carries (8 bits, ports d/ld/clk/q) - program whatever sequencing you want
  around it with gates.
- Canvas: drag nodes; drag from an output pin to an input pin to wire - routing now **bends
  around component bodies** and stays orthogonal; **select several pins and auto-route them in order**
  to an equal number of targets, so a whole bus drops in one go; scroll to zoom, drag empty space to
  pan, Delete removes the selection.
- Bit order is most-significant-first (left/top), pins are labelled with their bit index.
- Simulation panel: toggle input bits; outputs read `binary =value ->strength`. The clock can be
  divided, paused and single-stepped, which is how a bus timing problem actually gets found.
- Every saved design carries a **UUID**; `/logicblock chip` lists, inspects, opens read-only and deletes
  designs by UUID or name.
- File manager: `config/logicblock/circuits/*.logicblock` (JSON, interchangeable with the
  standalone web editor).
- Built-in chips: AND Demo, Half Adder, Full Adder, Decoder 2to4.
- **Truth table recognition**: a design is reduced to its input/output table with ports ordered by name,
  so a hand built adder is recognised as a half adder. Recognition also buys speed: a recognised design
  used as a chip is evaluated as a closed form instead of settling gate by gate.

### Width and redstone strength

| Width | Input (strength → value) | Output (value → strength) |
| --- | --- | --- |
| 1 bit | above 0 counts as 1 | 1 → 15, 0 → 0 |
| 2 bits | 0-3 → 0, 4-7 → 1, 8-11 → 2, 12-15 → 3 | 0 → 0, 1 → 7, 2 → 11, 3 → 15 |
| 4 bits | taken directly 0-15 | taken directly 0-15 |

Cables carry wider buses (up to 128 bits) with the same mapping, and lossy ones subtract by distance.

The rack and the memory bank also accept a **drawn circuit as their input and output semantics**: hold a
chip and press the button in their panel and the design is burnt into the block (the item is not
consumed, because this is a configuration rather than an ingredient). The bus word then feeds the
design's input ports in order and its outputs decide what the machine does, so a convention like "bit
zero means page two" needs no code change. An unprogrammed machine reads its word directly, which is why
these blocks work straight out of placement.

### Commands

`/logicblock <group> <action> [args]`, permission level 2:

- `cable loss <blocks per point>`: the attenuation rule, 2 by default.
- `storage registerCapacity | stickSize | diskSize | heapMemory | virtualMemory | terminalUpload`:
  register size (2048 bits by default), stick size (16 KB), disk size (4 MB), heap and virtual memory
  caps, terminal upload cap.
- `disk list | info | view | unused | delete`: every image on the server, its size and damage, a hex view
  of one, the ones untouched for a long time, and deletion by UUID. The UUIDs in chat are clickable and
  arrive as a completed delete command.
- `chip list | info | view | unused | delete`: the same for saved designs, and every one of them takes a
  UUID or the name you gave the circuit (`view` opens it as a picture you cannot edit). The stale listing
  clicks into the delete command.
- Tab completion works on both UUIDs and names, and a name with spaces is offered quoted so typing it
  stays one argument.

### Advancements

Eighteen, following the line from the packaging table through circuits, cable boxes, repeaters, clocks,
registers, memory, disks and controllers to the microscope. Seven are trophies rather than steps: assembling
a drive out of QLC cells (*Boss, Is This Disk Right?*, hidden), owning a fully dead disk (*Red Label of the
West*, challenge), saving a design that turns out to be a known building block (*That Is Just An Adder*,
challenge), burning a drawn circuit into a storage machine (*It Is Just A PLC*, challenge), driving more
than one panel from a single controller (*A Wall Of Its Own*), moving a file from your own machine onto
a disk through a terminal (*Bytes From Outside*), and getting a test assembly program to run out of your own
memory with the right answer (*A General Purpose Computer*, challenge).

The assembly instruction set is the mod's own, because the design left it open: three bytes per instruction
(opcode, a, b), four eight-bit registers, 256 bytes shared by code and data, nine opcodes, byte-addressed
jumps, and a 4096 step budget so a program that never halts is refused. `/logicblock computer program` prints
the test program as hex; `/logicblock computer run <image>` reads the bytes out of a memory image the player
filled themselves - terminal upload, rack page, or the hex panel - and only 55 in the answer cell earns it.

### Debugging tools

The microscope reports, for whatever the crosshair is on: a design's name, UUID, node and wire counts
and the colour and live value of every painted face; a cable's width, whether it is lossy, how wide its
driver really speaks and how many hops in it sits; a register's DMA depth and clock divider; a rack's bad
page count; a terminal's upload progress and the file it is holding for a display; an input controller's
source and how many words it has delivered. The warnings are the
reason to wear it: a signal wider than the
cable is reported as clipped, a lossy run that has eaten a lane is reported dead, and a register whose
DMA never drained or a disk with bad pages says so. Those numbers come from the same walk that resolves
the network, so reading them costs nothing extra.

### Performance

- Combinational logic that must run in one tick compiles into bit vectors packed into longs, one bit per
  signal, instead of allocating per port per pass and stringifying the whole state to decide whether it
  settled.
- Network and device discovery are cached against a network epoch and recomputed only when a cable or a
  rack's contents change; a single resolve has a node budget, and cables in weakly loaded or unloaded
  chunks neither compute nor get pulled for values.
- Memory and disks are sparse and paged on disk, and every inspection window is 256 bytes, so a wide bus
  cannot exhaust the heap.

### Compatibility

- Minecraft **1.21.1**, NeoForge **21.1.236 or newer**, Java 21.
- The wrench is registered under `#c:tools/wrench`; third-party wrenches using that tag or an id
  containing `wrench` (e.g. Create) can also pick up circuit blocks with their data.
- The cable box panel, the storage panels and the editor share one UI kit (colours, buttons, hit
  testing), which is why the hex viewer looks the same on a register, a bank and a rack.
- Everything Create related is **optional**: the goggle merges read the `#logicblock:goggles` and
  `#logicblock:aviation_goggles` tags and their recipes carry a `mod_loaded` condition, so they
  disappear without Create instead of failing to load.

### Known limitations

- Textures are placeholders and will be replaced.
- Circuit, memory and disk files live in the server's own directory on multiplayer.
- NeoForge older than 21.1.236 is untested, so it is not claimed as compatible.
- Create's two machine-side hooks are an **optional compile layer**: `src/compat/java` joins the build only when
  `libs/create-1.21.1-6.0.10.jar` is present (`./gradlew fetchCreate` pulls exactly that file and checks its pinned
  sha1), the core reaches it through one reflective call, and nothing loads while Create is absent. Grinding a
  crystal blank takes four ticks off its period - Create's millstone casts whatever it matched to its own
  `MillingRecipe`, and its recipe JSON cannot derive an output from an input's NBT, which is why a serializer of
  our own is needed. The blank keeps everything else about itself.
- Reading a dropped item as a number or a label already covers items from other mods, Create included:
  the input controller's item source never checks which mod an item belongs to, and a test counts a block
  item from our own namespace to say so.
- The same layer lets Create's display linker pull decoded text straight from an output manager, in the encoding
  the operator picked and capped to the rows a board has; a picture offers nothing rather than a wall of glyphs.
- **Both sides are tested.** The ordinary build runs 251 legs without Create and confirms the three gated resources
  and the compat serializer are absent; `./gradlew runGameTestServer -PwithCreate` boots Create 6.0.10 with
  the Flywheel 1.0.6 and Ponder 1.0.82 nested inside its own jar and runs 254 legs - the grinding table is fetched the
  way the millstone fetches it (`AllRecipeTypes.MILLING`, cast to `MillingRecipe`, matched, timed, rolled), so a 256
  tick blank comes back at 252 and one already at the floor is refused, and the display source Create finds for an
  output manager is ours and names itself without reaching for a registry id it does not own. The machine itself is
  not driven: a millstone in a test template holds speed zero until it joins a kinetic network, and rotation is
  Create's own tested code.
- The compat classes extend Create's types, and NeoForge lists every class in a mod file reflectively while collecting
  game tests and event handlers - reading a signature that mentions `DisplaySource` is enough to throw - so one switch
  covers both halves: `-PwithCreate` compiles the compat sources and puts Create on the run classpath, while the plain
  build ships a jar with no Create reference in it. Publish the compat variant as a second file beside the main one.
- The *general purpose computer* trophy is in, with the instruction set designed here because the document
  leaves it open: three bytes per instruction, four eight-bit registers, 256 shared bytes of code and data,
  nine opcodes, byte-addressed jumps, 4096 step budget. Run `/logicblock computer program` for the hex of the
  test program, put it into a memory image of your own, and `/logicblock computer run <image>` awards it only
  when the answer byte comes back 55.

### License and feedback

MIT licensed. Source: https://github.com/yuyifan0723/logicblock
Please open an issue for bugs or suggestions.
