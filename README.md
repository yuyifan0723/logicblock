# Logic Block (NeoForge 1.21.1)

A programmable redstone circuit system.

## Items

- **Chip Packaging Table** – opens the circuit editor. Hold a logic circuit and
  right-click the table to edit it; the result is written back into that item.
  `Chip` packages the current circuit into a new logic circuit item in your inventory.
- **Logic Circuit** – carries a circuit. Place it as a block, or use it as a
  black-box chip inside another circuit.
- **Logic Wrench** – sneak + right-click to cycle the current bus color;
  right-click a circuit face to paint it; sneak + right-click a circuit to pick it up.

## Editor

- Component palette: AND/OR/NOT/NAND/NOR/XOR/XNOR, input/output, chips
  (built-in half/full adder plus logic circuits in your inventory).
- Drag nodes, drag from an output pin to an input pin to wire; routing bends around component
  bodies and stays orthogonal. Scroll to zoom, drag empty space to pan, Delete removes selection.
- Bit order is most significant first and pins are labelled with their bit index.
- Simulation panel toggles input bits and shows output bits live.
- Files: save/load `.logicblock` JSON under `config/logicblock/circuits`.
  The format is compatible with the standalone HTML editor.

## State and storage

Chips are purely combinational: there are no latches inside a circuit. Use registers, memory or
disks for state so chip blocks stay stateless and can be batch-evaluated in one tick.

## World behavior

Each block face is painted with one of six bus colors. A face whose color matches
an input node reads redstone into that port; a face matching an output node emits it.
Signals are evaluated in a single tick with a pull-based model, so there is no
per-block redstone delay. Port widths of 1, 2 or 4 bits map 0-15 redstone strength
to values (1 bit: 0/1, 2 bit: four segments, 4 bit: raw strength).

## Build

```
gradlew build
gradlew runClient
```

## License

MIT, see [LICENSE](LICENSE). The Modrinth project page text lives in [MODRINTH.md](MODRINTH.md).
