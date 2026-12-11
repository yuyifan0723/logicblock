# Logic Block (NeoForge 1.21.1)

A programmable redstone circuit system.

## Release state

`1.1.0-beta.1` is the current build number and it is deliberately a pre-release: everything the design
document asks for is implemented and held by 251 headless game test legs (254 with the Create compat layer,
251 with Short Circuit loaded), but the parts no automated test can judge - how the generated textures and
models look, the microscope HUD layout, and whether the crafting and decay numbers are fun - still need a
human pass in a real client. Nothing gets tagged as a formal release until that pass says so.

## Items

- **Chip Packaging Table** – opens the circuit editor. Hold a logic circuit and
  right-click the table to edit it; the result is written back into that item.
  `Chip` packages the current circuit into a new logic circuit item in your inventory.
- **Logic Circuit** – carries a circuit. Place it as a block, or use it as a
  black-box chip inside another circuit.
- **Logic Wrench** – sneak + right-click to cycle the current bus color;
  right-click a circuit face to paint it; sneak + right-click a circuit to pick it up.
- **Redstone Cable** – lossy types in 4/8/16/32/128 bits and lossless types in 1/2/4/8/32,
  plus the 128-bit high throughput cable used by the storage buses. A cable is never refused a placement next
  to another cable: what the wide widths refuse is carrying the word around a corner, which the solver enforces
  by walking straight through, the way a rail runs. Each cable records its joined faces in its state, so the
  model grows one stub per connection and F3 lists which faces are live. The 1-bit lossless and 4-bit lossy
  widths may bend and branch, and the high throughput cable is data rather than wiring and routes wherever the
  player lays it.
- **Cable Box** – a patch panel: each face gets a role, a bus color, a width and an offset, so a wide bus can
  be split and shifted, and the redstone widths can be turned.
- **Signal Repeater** – retimes and re-quantises a bus, one tick of delay, with an automatic
  width calibration between 1 and 128 bits.
- **Crystal Blank / Glass Cutter / Oscillator** – melt and cut crystal, then cut it to a period;
  the oscillator emits a square wave that locks its phase on a rising edge.
- **Liquid Crystal Bottle** – brewed, not synthesised: glittering redstone dust into a strong
  healing potion. The bottle is not consumed.
- **Ceramic Capacitor / Memory Die / Memory Stick / Memory Bank** – the RAM chain. A bank holds
  up to four sticks, two by default.
- **Shift Register** – the processor side of the bus: 64 bits of commands in, 64 bits of results back,
  thirty two slots of cache, immediate reads, writes and shifts, and a background DMA that trades a
  thirty two bit word with the bank every four ticks.
- **Screen** – 16 by 16 pixels per panel, tiled into a wall by an output controller, drawing from preset
  decoders rather than a player written renderer.
- **Output and Input Controllers** – carry the bus across ten blocks. The output side picks which region
  of shared storage a wall displays, the input side decides where incoming words are written and can read
  a vanilla item drop as a number or a label instead of a wire.
- **Keyboard and Mouse** – block side input devices that map keys to bus words for an input controller.
- **Terminal** – uploads a file from the player's machine to the server, streaming or buffered. It deletes
  the server copy once the transfer ends unless the operator asks it to keep one, in which case a display
  next to it can show the file.
- **Portable Microscope** – worn or held, it shows what a machine is doing and why a bus is not working.
- **Flash Cell / Storage Unit / Solid State Disk / Disk Rack** – the ROM chain. Cell grade sets the
  erase budget (MLC 32000, SLC 16000, TLC 8000, QLC 4000 writes) and a disk inherits the grade of
  the weakest unit inside it. A rack holds eight disks, pages a 256 byte window of the image, and
  lets an operator click a byte and type two hex digits to change it – which still costs the disk
  an erase and can itself create the next bad page.

## Input and output

- **Logic Screen** – a 16 by 16 panel of four bit pixels. A 64-bit frame carries a row, which half
  of it, and eight colour indices, so a full refresh is 32 frames. An idle word leaves the picture
  alone and one opcode blanks it. The panel is a plate two pixels thick that stands at the face the
  block is pointing at - the direction is in the block state, so the model turns with it - and the
  picture is drawn on that one face only, by a block entity renderer. The wrench still aims the
  display face and the bus face separately.
- **Output Controller** – binds a machine within ten blocks (straight line, not a box) and re-emits its
  64-bit word on every
  other face, so a bus can cross a room it cannot be cabled through.
- **Input Controller** – reads a word off its own face and pushes it into the devices it is linked
  to, which is how a keyboard reaches a register in another room. It links to **several** devices at
  once, because one bank rarely holds a whole program, and what it sends out is whatever its own
  design says the gathered word means: hold a logic circuit and load it into the panel to turn the
  raw word into page, enable and data fields, the same way a rack or a bank is configured.
- **Linking** – shift and left click a controller to pick it up, then shift and left click the
  machines it should reach, one after another, and click the controller again to put it down. While
  a link is held the client draws a dotted line to whatever the cursor is on and to everything
  already attached, which is the feedback Create gives when you lay track. Nothing binds on a single
  click, a block that is not a machine is refused with a chat line, and an idle link expires after a
  minute so nobody leaves a server holding positions in chunks they walked away from.
- **Data Terminal** – uploads a file from the operator's machine into a disk in a bound rack, in one
  of two modes. Streaming hands each page to the image as it arrives, so a large file costs one page
  of buffer and the drive fills while you watch; buffered keeps the transfer in a staging file under
  `config/logicblock/terminal` and only writes the image when the upload completes, so a half sent
  file never appears on the disk. Cancelling, closing the panel or unloading the block gives the
  clusters back. The staging file is deleted when the session ends unless delete after use is off, which
  leaves it readable by an output manager standing next to the terminal; the size is capped by
  `/logicblock storage terminalUpload`, and names are trimmed to what a directory entry can hold.
- **Input Keyboard** – right click captures the keyboard; every key becomes an eight bit code on the
  bus, held until it changes. Left shift lets go, and closing the panel releases it as well.

## Portable microscope

Worn in the helmet slot (or simply held, so it works with trinket slots without depending on one),
the microscope draws a readout of whatever the crosshair is on: a circuit's design name, its UUID,
node and wire counts and the colour and live value of every painted face; a cable's width, whether
it is lossy and how many levels the run has already lost; a register's queue depth and clock
divider; a rack's bad page count; a terminal's upload progress and the file it is holding for a display.

The warnings are the reason to wear it. A narrower signal on a wider cable is fine and never
warns; a signal wider than the cable is reported as clipped; and a lossy run is reported dead once
it has eaten the lane, which the reach rule computes from lane strength rather than cable width.
Both numbers come from the resolver itself, which already walks the run with a distance and a source
value, so the cable records how wide its driver really speaks and how many hops in it sits at no extra
cost per tick. The driver's width is probed without the cable's mask on purpose: a masked reading is by
construction never too wide for the cable, which would have made the clipping warning impossible to
reach.

The severity of a cable's problem is a single number that both the HUD line and the particle cue read, as
the design asks for a visible cue rather than only text: sparks where the run is dead or the word is
wider than the cable, smoke where it is merely fading, nothing otherwise. A test pins the tiers, including
the fatal case at zero distance, which is the one that only a width check can catch.

With Create installed the microscope merges with the engineer's goggles or the aviation goggles into a
separate helmet of its own, which still carries the lens. Both combinations take their goggles from a
`logicblock:goggles` or `logicblock:aviation_goggles` tag, so any pack can add to them, and both
recipes are gated on Create being present and vanish without it.

Recipes follow the tables in the design document item by item. A test loads each one, fills a grid from
its own ingredients and checks that the result is the item and the count the document names, which is a
stronger claim than the files merely parsing: forty eight capacitors, eight cable boxes, four cells per
cable width and a single 128 bit harness are all asserted.

## Operator commands

`/logicblock` exposes the knobs the design puts in the operator's hands, each group level 2, plus one node
any player may type:

- `guide` - the route through the mod, in the order the machines start paying for themselves: wire it, time
  it, remember it, show it, run it wide, each stage spelling out the items it reaches. The design defers a
  Ponder style tutorial and says to self design one meanwhile, and this is that meanwhile: the stages are a
  table rather than prose, so a leg can hold every name it prints against the item registry and both
  language files, and the permission split is tested from both sides - a survival mock that was never opped
  can read the guide and is refused all five knob groups.

- `cable loss <1-64>` – blocks per level lost on a lossy run.
- `storage registerCapacity|stickSize|diskSize|heapMemory|virtualMemory|terminalUpload` - the design's five
  sizes plus the terminal cap. Each one is typed through the live command tree in a test, and the value has
  to reach the setting it names: `registerCapacity` was capped at its own default, which meant the knob could
  only ever shrink a register, so the range now runs from 64 to 65536 bits.
- `disk list` – every image on the drive with its real size; each id is clickable.
- `disk view <uuid>` and `disk unused <days>` – the first opens a read only hex panel on an image the
  operator holds no item for; the page grant is taken back when the panel closes. The second lists
  images by when they were last used, which the mod records itself because most Windows mounts never
  update filesystem access times, and its ids click into the **delete** command rather than the look.
- `chip list`, `chip info`, `chip view`, `chip delete` and `chip unused <days>` – the ledger of
  programmed designs. A placed chip records its UUID, dimension, position, size and the last moment
  it evaluated, in `config/logicblock/chips.json`, so a design in a chunk nobody visits any more can
  still be found, described and forgotten. Every one of them takes a UUID or a design name, since an
  operator remembers what they called a circuit, and Tab offers both (a name with spaces is offered
  quoted so the argument survives being typed). `chip view` opens the saved file as a picture of the
  circuit with nothing editable in it, and every identifier and name in the output is clickable: the
  browse listings click into `info`, the unused listings click into `delete`.
- `disk info <uuid>` and `disk delete <uuid>` – both tab complete against the installed images.

Every one of the ten documented commands is now typed against the dispatcher and checked for the effect it
promises, rather than only proven to exist as a node in the tree. The two that open a client panel (`disk view`
and `chip view`) go as far as a headless server can: the command resolves the image, issues and revokes the
page grant, and the final packet is the one step that needs a real client, so the leg states that plainly
instead of pretending the send happened.

## Editor

- Component palette: AND/OR/NOT/NAND/NOR/XOR/XNOR, input/output, chips
  (built-in half/full adder plus logic circuits in your inventory).
- Drag nodes, drag from an output pin to an input pin to wire; routing bends around component
  bodies and stays orthogonal. Scroll to zoom, drag empty space to pan, Delete removes selection.
- Right click builds a **bus**: pick several pins, then right click the other side, or click the
  component body to pair the whole bundle in bit order. Delete cancels the selection.
- Bit order is most significant first and pins are labelled with their bit index.
- Simulation panel toggles input bits and shows output bits live.
- Files: save/load `.logicblock` JSON under `config/logicblock/circuits`.
  The format is compatible with the standalone HTML editor.

Disk images are structured the way the design lists it: a superblock, a cluster allocation table, a
directory of files with their byte sizes, and a partition table of up to four named extents. Writing into a
partition cannot cross its edge, a failed write releases the clusters it had taken, and a partition holding a
file cannot be removed.

## State and storage

A design carries no state of its own. The **memory cell** (`d[8]`, `ld`, `clk` in, `q[8]` out, latching on a
rising edge with the value appearing the next tick) is a component an author places, not something the
packaging table installs: opening an editor to look at a circuit should not leave it holding a numbered
program, so the UUID arrives when the design is committed - saved to the item, or placed as a block. Files
that already contain a cell keep working, and the cell can now be deleted like anything else. Real storage
belongs to the memory bank, the register and the disks, whose own panels are where a player goes to look at
bytes.

Chips other than that cell stay combinational, so a circuit block can be batch-evaluated in one
tick. Real state belongs in the register, the memory bank and the disks.

### Flash wear and bad pages

Solid state disks age the way the design describes. Cells come in four grades keyed to the width of the
lossless cable they are built around, and the cheap ones die first: MLC 32000 erase cycles, SLC 16000, TLC
8000, QLC 4000. The same width decides how many cells one craft yields, one through eight, and a test now
runs all four tables and reads the grade back off the result, because the serializer had been flattening
both: it forced the count to one and left the grade off the cell, which made every crafted cell read as
QLC, the shortest lived grade. Inside the budget a write is exact and free of risk. Past it, every write
has a 0.05% chance of deepening one page's damage by one level, up to a ceiling of eight.

Damage is deliberately not a switch. A page at level one reads wrong rarely and by a single bit; a page at
level eight reads wrong often and by several bits at once, so a drive decays in usefulness before it
disappears, which is what makes chasing a bad block a real activity rather than a coin flip. A test walks
all eight levels and asserts the ordering is monotonic in both the chance and the number of bits, with the
ruler itself checked: level one must still be able to read wrong, and must be strictly milder than level
eight, or the ordering would be vacuous. When every page of a disk is gone the drive is declared dead and
the trophy fires.

### Resident and virtual memory budgets

Two of the operator's knobs are about how much the server is allowed to hold: `heapMemory` (64 MB by
default) for pages kept resident, and `virtualMemory` (256 MB) for the total size of the image files. They
are read by `MemoryBudget`, which is what makes them more than text in a config file.

A read that finds the resident budget spent still reads correctly and is then dropped instead of being
cached, which is the design's hot and cold split. A **write** never spills: it evicts from its own cache
until there is room, and eviction writes the page out first. That ordering matters more than the budget
idea itself, because `flush` only knows how to save pages it can still find in the cache, so dropping a
dirty page would silently lose the player's storage. The test that pins this writes thirty two pages with
the resident budget already exhausted, then reopens the image from scratch and requires every marker to be
there; without the write-back it lost thirty one of thirty two.

Images are accounted against the virtual budget, and installing a stick that would not fit is refused with
a log line, which is where the design's "stops players expanding memory forever" actually bites. A terminal
that is asked to keep an upload is counted the same way, because that file is the one thing here which
outlives its transfer: over budget the upload still lands on the disk, the copy is deleted and the refusal
shows on the terminal. The
`storage` commands answer with a one line summary of what is resident and what is on disk.

### Shift register bus

The 128-bit duplex cable is two independent 64-bit lines, so a command and the previous result
travel in the same tick.

Uplink, one frame per tick (20 Hz): `63-60` op, `59-55` slot, `54-31` address or immediate,
`30-24` flags, `23-0` reserved. Ops are NOP, READ, WRITE, SHIFT, LOAD, STORE, STATUS; flags carry
wide response, shift direction, shift mode (logical, arithmetic, rotate) and serial mode. A WRITE
is followed on the next tick by a frame that is the bare 64-bit data.

Downlink: `63-60` status, `59-55` slot, `54-48` flags, `47-0` data, or the whole 64 bits when the
command asked for a wide frame. Status zero means the line is quiet. A read answers two ticks
after the command, a write acknowledges one tick after its data frame, a shift one tick after the
command.

The cache is 32 slots of 64 bits, which is the whole 256 bytes a five bit slot field can name.
READ, WRITE and SHIFT touch it at full speed. LOAD and STORE only mark a slot: the background DMA
puts one 32-bit transaction on the memory bus every four ticks and writes dirty slots back on its own,
so a 64-bit slot moves in two transactions while the front end keeps running. A read miss answers BUSY
and the processor retries.

The two transactions of one slot are serialised, not interleaved, and that is a correction to the design's
eight tick estimate rather than a simplification. The bank runs on its own clock - one cycle per three
ticks at five hertz - and needs a cycle to accept a read plus its own latency before the word appears, so
an answer can arrive a beat or two after the request that caused it. With both halves of a slot in flight
the register then claimed the high word for the low half and quietly swapped them, which is exactly the
sort of fault that synthetic answers cannot see. It now keeps one transaction outstanding, holds the line
at NOP while it waits, and takes the answer only after the bank has had room to publish. The proof is a
test that puts a real bank beside a real register and lets the world tick: store must land in the bank's
file and load must come back out of it.

### Memory bank bus

One shared 32-bit line: `31-30` opcode (NOP, READ, WRITE, REFRESH), `29-26` spare, `25` idle strobe,
`24` enable, `23-0` byte address in a 16 MB space where the top two bits pick one of four sticks. A write
commits on the following cycle, whose word is the pure payload; a read returns on the fourth
cycle. The bank accepts no more than five cycles a second and idles on NOP. Contents live in a
sparse file under `config/logicblock/memory`, so a bank that never gets written costs nothing.

One spare bit is spent on the design's bit select: with `26` set, a write takes the word after its value
as a bit mask and commits a read-modify-write, so a single bit of memory can be changed without reading
the word back over the bus first. The design's original sketch listed row, column, sector and bit fields
summing to thirty three bits behind a "32 bit input" heading, which cannot fit; byte addressing plus this
mask is what closes the gap, and any other field layout an operator prefers is a program on the input
face rather than a change here.

## Shared storage over the wide bus

A 16 by 16 screen at true colour is 6144 bits a frame, so the display side cannot be fed frame by
frame over a bus at any sane rate. What it needs is not bandwidth but an address.

`StorageBus` is the boundary rule: only the high throughput cable carries addresses. Devices plugged
into it, or standing directly against a machine, are advertised to the terminals and controllers on
that run, and a fixed width lossy or lossless cable stays a signal path and reveals nothing. Discovery
walks the run once and caches the answer against the network epoch, so it is recomputed when a cable
is placed or removed *and* when a rack's disks change, because the rack is advertising them.

`SegmentStore` then splices regions of several devices into one byte range, which is what lets a frame
buffer live across drives, be written by whichever compute cluster produced it, and be read by a screen
on its own clock without either side knowing about the other.

Writing is the mirror image, and it lives on the input controller: press the capture button once per
device the wide bus can see and the last one turns capturing off. Each new word arriving on its input
face is then logged eight bytes at a time into that region, with the cursor walking forward rather than
stamping one place, and a full target stops rather than overwriting what is already stored. Because a
bank keeps its own page cache, a bank near the controller is told to forget the region it just lost, so
what the panel shows afterwards is what the input actually wrote instead of what was cached before it.
One path is covered end to end: a key pressed on a keyboard ten blocks away arrives as its mapped code and
has to be readable in the bank's image, with a second key logged after it.

The same panel also has a source button, because the design says the input side may read an item and not
only a wire. It cycles bus, count, text: count turns the nearest vanilla item drop within the binding range
into a number, which is what a machine reports when it wants to know how much it just made, and text writes
that item's identifier into the capture region so a screen can spell it out. A drop that is picked up is
replaced by the next one in reach, so a line that dumps its output where the controller can see it keeps
reporting, and empty air reads as zero rather than holding the last value. The reader never asks which mod an
item came from, and one test says so by counting a block item of our own namespace - which is what makes the
design's "or certain items from Create" half of that sentence true today, without this mod depending on Create.

### Tiled screens

A panel can be bound to a framebuffer instead of a bus word: a segment list, a format, a byte offset,
and where it sits in the wall. It then pulls its own 16 by 16 tile every few ticks and draws it, while
the compute side writes pixels into shared storage and never addresses a screen at all. A wall takes the
nearest panels within ten blocks of straight line distance, and no more of them than it has tiles, so two
walls ten blocks apart do not reach into each other.

Two preset formats, because the design does not want players writing renderers. `INDEX4` is a byte per
pixel into the sixteen colour palette, which is exactly what a panel can show. `RGB565` is two bytes a
pixel and gets expanded and quantised to the nearest palette entry, which is the cheap way to carry a
picture over a wide cable and give up the difference at the last step.

A four by four wall is 64 by 64 pixels, which is 4096 bytes a frame indexed, or 8192 in true colour.

The glyph atlas is a real monospaced face rasterised into six by eight cells and committed as base64,
because the block that produces the pixels runs on a dedicated server, where there is no font, no
renderer, and no client to ask. Latin-1 is covered; anything else, including a byte sequence cut in
the middle of a character, draws a hollow box so a broken encoding is visible rather than silent.
The bus never sees any of it: the numbers that made realtime rendering impractical simply stop
mattering once the picture lives in storage.

### What a display may read

Opening an output controller's panel walks its wide bus and lists what is there. The list is the
contract: `ResourceSource` is an address range of a live store, one page of a disk, or the file a
terminal is still holding, and those are the only shapes a display can bind. A range carries the device
identifier and a byte order because that is a property of whoever wrote the data, and a panel reading
little endian bytes that a cluster packed big endian produces something that looks almost right.

A disk is never a loading point. The rack copies the page it is showing into the register or bank on
its ship face, either once or on a paced pump that steps through the clip and wraps at the end, and the
wall reads that live store afterwards. This is the same arrangement a real machine uses: disk to memory
to video memory to panel. A drive that is read once a frame would be slow, would wear out, and would
be asked to behave like RAM, which it is not.

The third source is the one the design names as the other input: a terminal with delete after use turned
off keeps what it received, and an output manager standing next to it can show it. Stream mode hands the
bytes to the image as they arrive and holds nothing locally, so retaining one reads the file back off the
disk; buffered mode already has the staging file. Either way the wall is reading a file the operator chose
to leave in place, not reaching into a drive on every frame, and the microscope line for that terminal names
the kept file until it is let go. Keeping one is charged against the same virtual memory budget as a memory
image, so a server at its limit refuses the copy instead of letting a player fill the disk one file at a time.

`MediaFormat` decides what the bound region is. Our own streams say so in a twenty byte header, which
also carries the wall size, the frame count and the frame stride, so video plays back without anybody
typing a width into a panel. Hand written data falls back to two one line heuristics: mostly printable
non zero bytes are text, otherwise anything with enough non zero bytes is a picture, otherwise it is
blank. The ratio is taken over the bytes that are actually written, because a terminal puts one status
line into a page that is otherwise empty and that is still text. The
detected kind is shown in the picker next to what is actually being drawn, because a guess can be wrong
and the operator gets the last word: the type button cycles auto, text, picture, video, and a video
stream's frame index only advances when the region declared more than one frame. A second button says how a
picture is packed, because two bytes a pixel and one byte a pixel are indistinguishable until somebody
states it: without that switch a cluster writing RGB565 could never be shown, only misread as twice the
width of indexed data. Text also has a byte
mode switch, UTF-8 or one byte per cell, which is what a page of CP437 from a compute cluster needs.

## Programmed input and output semantics

The rack and the memory bank take a drawn circuit as a word transform, which is what the design means by
editing gate logic to define what a machine's inputs and outputs mean. Hold a chip and press the button:
the design is burnt into the block, not consumed from the inventory, because this is a configuration
rather than an ingredient, and yanking the chip back out of a slot must not silently change what a
running bus means.

The contract is positional. The incoming word fills the design's input ports in order, lowest port
taking the low bits, and the output ports concatenate back the same way. A design that emits fewer bits
than the machine's layout narrows what the machine sees, which is the point rather than a trap: the
program decides what the word is. An unprogrammed machine reads its bus word directly, which is the
documented default, so a rack with nothing in it still works as a page selector.

On the rack that means bit zero can mean page two, or that a compute cluster drives a one hot page select
decoded out of eight lines. On the bank the same hook sits in front of the command decode, so an operator
can build whatever addressing they want without waiting for the layout to be widened in code. The design
itself never travels to the client: a chunk sync carries the label, which is all the panel needs, and
that keeps a hundred kilobyte schematic off the wire every time somebody places a cable.

## Preset recognition

`CircuitSignature` reduces a design to its truth table, with input and output ports ordered by name,
so two drawings of the same function produce the same string. The editor shows what it recognises
next to the design's UUID, saving a design that turns out to be a known building block marks the
player, and the built-in set covers an AND demo, a half adder, a full adder and a 2 to 4 decoder.

Recognition is not only a label. `PresetKernels` carries a closed form for each of those four, so a
design used as a chip that matches one is evaluated as a couple of bit operations instead of being
settled gate by gate, with the match cached per design. The nested chip path only: a design placed as a
block is still walked, because the diagnostic view reads the values on its interior nodes and a shortcut
that skipped them would draw an empty schematic. Tests compare every kernel against the netlist it was
cut from, and a negative leg asserts that an unrecognised design records no kernel use, so a counter
that never moves cannot pass as speed.

## Evaluation cost

The evaluator compiles a design once into integer subscripts and evaluates it with one bit per
signal packed into longs, instead of allocating an array per port per pass and formatting the whole
state to decide whether to stop. A design whose memory cell or nested chip is actually read falls
back to the general path, and a test sweeps every preset over every input combination comparing the
two, so the fast path cannot change a result.

## Inspection and debugging

All three storage panels show their contents as a **hex dump**: the register renders its whole
256 byte cache, the bank and the disk rack page a 256 byte window loaded on the server. Both expose the clock — slower,
faster, pause and single step — because a bus moving twenty frames a second cannot be followed by
eye and the same machine at one frame a second shows every transition.

## World behavior

Each block face is painted with one of six bus colors. A face whose color matches
an input node reads redstone into that port; a face matching an output node emits it.
Signals are evaluated in a single tick with a pull-based model, so there is no
per-block redstone delay. Port widths of 1, 2 or 4 bits map 0-15 redstone strength
to values (1 bit: 0/1, 2 bit: four segments, 4 bit: raw strength).

Storage blocks read whatever machine faces them, so pointing two configured faces at each other
is enough to move a bus; cables are for reaching across distance. On a lossy cable every four-bit
lane loses one redstone level every two blocks by default (`/logicblock cable loss <1-64>`), only
along a continuous run of the same type, and a cable box restarts the count. Because the decay is
per lane, an eight bit payload on a 32-bit lossy cable dies at thirty blocks just like a four bit
one: the width decides what fits, not how far it travels.

The resolver walks a network once per change rather than once per block, covers a thousand cables
per resolve so a huge grid settles over several ticks, and leaves a cable that touches an unloaded
chunk dirty instead of caching a value derived from blocks nobody had loaded. `settlesAt` is the rule
in one place, and a pair of tests covers it from both sides: resolving a cable a hundred thousand blocks
out must leave its epoch and value untouched, while the same call in loaded ground must stamp an epoch and
carry the neighbouring chip's value. Without the second half the first would pass even if the guard always
refused to work.

Breaking a machine gives something back. A chip returns as a circuit item carrying the same design,
identity and all, and a cable returns as its own width; a rack hands over the drives it was holding.
Those items are produced by the block entity rather than a loot table, because what comes out depends
on what was configured inside, so the drop happens in `onRemove` - which every way of removing a block
passes through, unlike the hand break hooks, and unlike them it also covers an explosion or a command.
Piston moves are excluded so pushing a machine about does not spawn a spare.

## Short Circuit bridge

Short Circuit (https://github.com/North-West-Wind/ShortCircuit) has no power API: its block entities read
inputs with plain `level.getSignal(pos, side)` and publish outputs by overriding `CircuitBlock#getSignal`.
So the bridge is vanilla redstone, and it is in `src/main` rather than the compat source set - nothing here
names a Short Circuit class, so it works with the mod absent and needs no switch.
`./gradlew fetchShortCircuit` still pulls `short_circuit-1.0.10-1.21.1-neoforge.jar` (288 KB, no dependencies
of its own, sha1 `5c3f4e14b8eff73ea833991fc4c61cd087304168`) for anyone checking the interop by hand.

- A redstone cable answers `getSignal` and `getDirectSignal` **at the open end of its straight run only**: the
  face has to be free and the face opposite it joined, so a cable in the middle of a run powers nothing beside
  it and never shows out of a side. What that end reports follows the width - a lossless run does not decay and
  reads as fifteen while anything is on it, a lossy one reads as the strongest of its four bit lanes, which is
  the level that survived attenuation. The high throughput cable answers nothing anywhere: it carries a word,
  not redstone, and it bends and splits without a box because a box is for splitting widths, not corners.
- A box face set to output answers with the nibble of the slice it publishes, which is how a wide word reaches
  a mod that speaks plain levels: the data bus shows nothing on its own, so one face reads the bus in and the
  other five publish four bits each at their own offset.
- The cable announces a change to its neighbours only when the level it shows moves, since a bus word turns
  over far more often than its redstone level does; the box tracks each face the same way.
- Two vanilla rules measured rather than assumed, both recorded in the tests. Redstone directions are
  backwards: `getSignal(side)` asks for the emission toward `side.getOpposite()`, which is why the box reads
  `publishedForFace(direction.getOpposite().ordinal())` just as the chip and the repeater already do. And
  because neither a cable nor a box is a solid conductor, `SignalGetter#getSignal` answers with the stronger of
  the block's own emission and the direct power of its neighbours, exactly as it does for redstone dust - so a
  face's own answer has to be read on the block state, where that maximum cannot hide it.
- The other direction already worked: a repeater turns a level back into bits, so a Short Circuit circuit's
  output enters the bus wherever it touches a repeater or a chip. It cannot enter through a bare cable, because
  a cable deliberately never reads redstone - two runs adopting each other's level would stop the attenuation
  maths describing anything, and the leg `showingPowerDoesNotMakeCablesReadIt` is what holds that line.

Ten legs in `RedstoneBridgeGameTests` hold this up, each seen to fail when the thing it checks was broken: a
lamp at the open end follows a driven run through a real repeater chain and goes out when the driver is pulled,
and stops lighting when the announcement is turned off; a cable joined at both ends answers zero on every face
while the last cable in the run answers fifteen; a lossy eight bit cable reading `0x5A` shows ten and reading
`0xF1` shows fifteen, so the level comes from the strongest lane rather than the near one; a lossless run shows
fifteen for one bit and for thirty two, and nothing when idle; a `0x1F2E3D4C` word on the data bus reads zero on
all six faces while the bus still holds the word; an L of three wide cables carries a word round the corner with
no box in it; and the box slicing is read back on five output faces at offsets nought through sixteen, which
expects five different nibbles and so cannot pass with a face or an offset mixed up.
`whatShortCircuitAsksForIsOurSignal` runs in every build, and with `-PwithShortCircuit` the real mod is on the
classpath: Short Circuit 1.0.10 boots beside this one, its `short_circuit:circuit` block is placed at the open
end and reads the signal, and the driven word is still the repeater's afterwards - reading this mod does not
write it.

## The test assembly program

The design leaves the instruction set of the general purpose computer trophy to whoever builds the mod, so
this is what it settled on, in `AssemblyMachine`: three bytes an instruction - opcode, a, b - four eight
bit registers, 256 addressable bytes shared by code and data, and nine opcodes (HLT, LOADI, MOV, ADD, SUB,
JZ, JMP, LOAD, STORE). Jump targets are byte addresses. A program runs until it halts, and one that runs
past 4096 steps is refused rather than left spinning.

`/logicblock computer program` prints the test program as the hex bytes it is made of, and
`/logicblock computer run <memory image>` reads that region out of a memory image the player actually
filled - through a terminal upload, a rack shipping a disk page, or two hex digits at a time in the bank
panel - runs it, and reports the answer byte. Only a program that halts with 55 in the answer cell earns
*A General Purpose Computer*; a program that stops with any other value runs, reports, and earns nothing.

The instruction set is deliberately the mod's own units rather than a borrowed one: bytes in memory, an
eight bit answer, and storage as the only interface, which is what makes the trophy about building the
machine rather than about typing into a translator.

## Asset gates

Four gates keep the shipped resources honest, in addition to the behaviour tests. Every registered block and
item must have a name in both language files, and the files must carry the same key set; every block must have
a blockstate whose model references all resolve, with every item pointing at a model that exists; every machine
must be built from parts rather than a cube with one picture on it, which is checked by walking each model's
elements for their bounds and following every face's texture to an image that exists and holds more than a
single flood colour; and the same depth check runs over the item icons. All of them read the mod's own
resources off the class path, since the server resource manager only assembles data packs and would report an
empty set as success. The model gate was checked by deliberately pointing one blockstate at a file that does not
exist, the parts gate by dropping one model back to `cube_all` and flooding one plate with a single colour, and
each went red by name.

The art itself is generated, so it can be retouched as code: `python tools/textures.py` rewrites the 16x16
plates under `textures/` and the 64x32 sheet the worn microscope is cut from (the head half of layer_1, laid out
as top, bottom and then the four sides, because painting anywhere else is what made the helmet look like a
smudge), `python tools/models.py` rewrites the machine models from box recipes, and
`python tools/preview.py` renders both into `build/preview` as isometric sheets. The preview is a sketch of
shape and texture only - no ambient occlusion, no neighbour culling, no block state rotation - so the last word
on how anything looks still belongs to a real client.

## Create compat

The design's two Create-side requirements cannot be met from data alone, so they live in
`src/compat/java`, a source directory that joins the build only when
`libs/create-1.21.1-6.0.10.jar` is present. `./gradlew fetchCreate` downloads exactly that file from
Modrinth's CDN and checks its pinned sha1; the jar is not committed and nothing here becomes a
published dependency. A build without the jar is the same mod without these two features, and the
core reaches the layer through one reflective call that does nothing unless Create is installed.

- **Grinding a crystal blank** takes four ticks off its period, a quarter of what the glass cutter
  removes. Create's millstone casts whatever it matched to its own `MillingRecipe`, so the recipe has
  to be a subclass of it rather than an independent one, and Create's recipe JSON cannot derive an
  output from an input's data, which is the whole reason a custom serializer exists here. The blank
  keeps everything else about itself; only the period changes.
- **Create's display linker** can pull the decoded text straight from an output manager, in whatever
  encoding the operator chose, capped to the rows a board has. A picture offers nothing rather than a
  wall of glyphs.

Both sides are tested. The ordinary build runs 251 legs with no Create and confirms the three gated
resources and the compat serializer are absent. `./gradlew runGameTestServer -PwithCreate` boots Create
6.0.10 along with the Flywheel 1.0.6 and Ponder 1.0.82 nested inside its own jar, and runs 254: the
grinding table is fetched the way the millstone fetches it - through `AllRecipeTypes.MILLING`, cast to
`MillingRecipe`, matched, timed and rolled - so a 256 tick blank comes back at 252 and one already at the
floor is refused; the display source Create finds for an output manager is ours and names itself without
reaching for a registry id it does not own. The machine itself is not driven, because a millstone in a test
template holds speed zero until it joins a kinetic network, and rotation is Create's own tested code.

Compat classes extend Create's types, and NeoForge lists every class in a mod file reflectively when it
gathers game tests and event handlers - reading a signature that mentions `DisplaySource` is enough to
throw - so one switch decides both halves: `-PwithCreate` compiles `src/compat/java` and puts Create on
the run classpath, and the plain build ships a jar with no Create reference in it at all. The compat
variant is meant to be published as a second file beside the main one.

## Build

```
gradlew build                  # compiles and runs the unit tests
gradlew runGameTestServer      # 251 headless game tests, exits on its own
gradlew runGameTestServer -PwithCreate       # the same suite plus the Create legs
gradlew runGameTestServer -PwithShortCircuit  # Short Circuit loaded, to check the bridge coexists
gradlew runClient              # only when a human needs to look at it
```

`runGameTestServer` is the acceptance gate for each stage: it opens no window, so it cannot leak
memory the way a client does. `fetchCreate` and `fetchShortCircuit` download the two jars the optional
runs need, each pinned by sha1 into `libs/`.

## License

MIT, see [LICENSE](LICENSE). The Modrinth project page text lives in [MODRINTH.md](MODRINTH.md).
