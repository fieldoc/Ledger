# EC11 encoder bench stand

A small printed stand that stands in for a circuit board while the plain-sleeve EC11 encoder is bench tested with DuPont leads. The encoder sits shaft up on a 2 mm deck, 14 mm above the bench. Pressing the knob pushes the body onto the deck, and the deck and its two side walls carry the force to the bench, so the solder joints on the pins take none of it.

![Stand with the reference encoder](encoder-bench-stand.png)

**Fitting the encoder.** Solder the wires to the pins first, with heat shrink over each joint. The pins pass through two wide openings (3.5 x 8.5 mm), so the joints go through with the wires already on. Push the two flat lugs through their slots and bend them outward under the deck with pliers. That holds the encoder down and stops it twisting. The wires leave through the open ends of the stand: the three encoder wires out one end, the two switch wires out the other.

**Mounting.** Four 3.4 mm holes in the feet take small wood screws into a scrap board, or use double-sided tape.

**Printing.** Print it standing up as modelled, feet on the bed. The deck bridges 25 mm between the walls, with no supports needed.

**Numbers.** Footprint 40 x 46 mm, 14 mm tall. Encoder pin row at 7.5 mm from the shaft axis, switch row at 7.0 mm on the opposite side, lug slots 3.4 x 2.0 mm at 5.6 mm either side of the axis, all from the Alps EC11E datasheet. The lug length isn't in the datasheet. If the lugs barely poke through the 2 mm deck, they can't be bent over: hold the encoder down with a dab of hot glue on each lug instead.

**Files.** `encoder-bench-stand.sc` is the SolidCraft design (parameters `deck_top_z`, `deck_t`, `wall_t`, `flange_t`, `lug_slot_x`, `lug_slot_y`, `pin_open_y`, `enc_open_x`, `sw_open_x`), `encoder-bench-stand-commands.json` its command list, and `encoder-bench-stand.stl` the stand alone for printing. The design also holds an `EC11 (reference)` body that is not printed.
