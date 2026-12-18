# Wall enclosure for the Lenovo Yoga Tab 3 8 (version 3)

A charcoal printed frame holds the tablet behind a bezel with a 2 mm, 45 degree bevel round the screen window (it was a 1 mm step until 14 Dec 2026, which needed support when printed front down), with a strip of oak and one aluminium knob on the right. The knob turns an EC11 rotary encoder read by an ESP32-C3 SuperMini, which sends the three encoder inputs (turn left, turn right, click) to the tablet. A small push button on the top edge presses the tablet's own power button. The whole unit hangs on two wall screws. Total depth from the wall to the front face is 30.8 mm, and the knob stands another 17.5 mm proud of that.

Front is z = 0 at the glass, x runs right, y runs up. The frame, back plate and every part below are in `print\` already turned to their print orientation.

## One-piece frame and back plate

On 18 Dec 2026 the frame and the back plate became single parts. They had each been printed in two halves to fit the old printer's bed, and the Creality K2 Plus has a 350 x 350 x 350 mm build volume. The printed seam pins on the frame, the two small grooves on the front face at the centre line that hid the frame seam, and the lap tabs on the back plate are gone. The full-height groove beside the oak strip is kept, and everything else (fit, screws, inserts, button, foam, oak) is unchanged. The split version's command list and STLs are in `..\backup-2026-12-18-before-split-removal\`, and `src\one_piece.py` makes the change to the earlier command list. The frame is 303.5 mm long, which takes up most of the bed's 350 mm, so centre it and keep any brim or purge line within the roughly 23 mm left at each end. The pictures in `renders\` were made before this and still show the split parts.

## Extra room at the left end

On 18 Dec 2026 the pocket grew 2 mm longer, because the real tablet was slightly too tight end to end. All of the extra room is at the left end. The right end stays registered to the tablet's power button, because the power pin only moves 1.4 mm when pressed. The left ribs, the pocket's left wall, the two left screw bosses and the back plate's recess behind the barrel all moved 2 mm left, so the left wall is now 6 mm thick instead of 8. A foam pad on each left rib holds the tablet against the right end. The model fits a tablet from 210 up to 212 mm long, checked with a 212 mm dummy. The parameter is `end_clr`, and `src/end_clearance.py` makes the change.

## Tablet fit

Refitted on 14 Dec 2026 to the edge-on section measured with the desk test stand (`hardware/yoga-tab3-test-stand/tablet_profile.py`). The first version was modelled on a Fusion file with a 20 mm barrel, and the real barrel is about 2.9 mm bigger, so the tablet would not have gone in.

The fitted section is 146 mm from the barrel edge to the far edge, with a 22.85 mm barrel, a back 9.05 mm thick where it flares into the barrel and 4.45 mm at the far edge, and a 23 mm concave sweep between them. The long side stays 210 mm. The model's `Tablet (reference)` is now this section extruded, in place of the Fusion part.

Gaps checked in the model against that dummy tablet:

| Where | Gap (mm) |
|---|---|
| Glass to the frame's front lip | 1.0, with foam |
| Barrel to the back plate recess | 1.0, with foam |
| Slab back to the four pillars | 1.0, with foam (pillar tops now at z -9.3, -5.9, -9.3, -6.3) |
| Short ends to the side ribs | 0.2 at the right end, 2.2 at the left end, with foam |
| Barrel end to the power pin tip | 0.45 |
| Right barrel end to the button block | 0.6 |
| Top corners to the pocket's rounded corners | 0.5 (unchanged, the side ribs stop it moving sideways) |
| Slab back to the trimmed boss web | 1.0 |

Nothing else in the frame, back plate or button parts comes within 1 mm of it, and the only overlaps in the model are the foam pads, drawn 0.75 mm into the tablet to show the squeeze.

What changed: the back plate recess behind the barrel; the four slab pillars re-heighted to the sloping back (the two at y 20 are 1.8 mm shorter, the other two 1.6 and 1.2 mm taller); the barrel foam pads moved into the recess; the power button parts, the headphone hole and the micro-USB plug moved to suit the new barrel; and the boss web trimmed. `src/fit_tablet_profile.py` makes these changes to the previous command list, which is kept with its STLs in `..\backup-2026-12-14-before-fitted-profile\`.

## Printed parts

Print the frame and back plate in PETG, because the tablet gets warm while it charges. PLA is fine for the small parts. 0.2 mm layers, 4 walls, 25 percent infill. No supports anywhere.

| Part | Count | Material | Print orientation | Rough size (mm) |
|---|---|---|---|---|
| Frame | 1 | PETG | front face down, the 4 mm chamfer touches the bed | 303.5 x 165 x 26 |
| Back plate | 1 | PETG | outer (wall) face down | 303.5 x 165 x 19.9 |
| Encoder bracket | 1 | PETG or PLA | plate face down, pillars up | 22 x 37.6 x 13.3 |
| ESP32 cradle | 1 | PLA | base down | 23.4 x 27.9 x 11.2 |
| Power pin | 1 | PLA | lying flat on its side | 19 x 10.2 x 4 |
| Power button plunger | 1 | PLA | standing on the button end, stem up | 10 x 10 x 28.5 |
| Power button ring | 1 | PLA | flat | 21 x 10 x 2.4 |

The frame and the back plate need a bed of at least about 310 x 170 mm.

The frame prints front-down so the visible face comes off the bed and the 23 mm lip over the tablet's top barrel is a first layer, not a bridge. The boss under each screw hole has a 45 degree web to the wall so it prints without support. The web on the left boss at y 35 has its top cut flat to clear the tablet's back, which leaves a 2.6 mm ledge off the wall: it prints without support but may droop slightly, and nothing touches it.

The back plate has a 20.5 mm wide, 2.85 mm deep recess across the inside face behind the tablet's barrel, so the plate is 1.95 mm thick there. It is on the top side as printed, so it needs no support.

## Bought parts

- 1 EC11 rotary encoder with a 25 mm D-shaft (6 mm), with its nut.
- 1 ESP32-C3 SuperMini.
- 1 aluminium knob, 32 to 34 mm across, for a 6 mm D-shaft (modelled at 33 mm, 18.5 mm tall), with its grub screw.
- 19 M3 heat-set inserts, 5.7 mm long (13 in the frame, 4 in the encoder bracket, 2 in the ESP32 cradle).
- 19 M3 x 8 button-head screws (back plate into those inserts).
- 4 M3 x 10 self-tapping screws (back plate into the top edge of the frame).
- 2 M3 x 8 self-tapping screws (power button ring).
- 2 compression springs, 6.0 mm outside diameter, 0.4 mm wire, 8 mm free length, about 0.35 N/mm. The same spring is used for the button return and the pin return.
- 3.0 mm dowel pins: optional. The alignment pins are printed, but a steel dowel can replace one if it snaps.
- Foam tape, 1.5 to 2 mm thick.
- 1 USB splitter that passes data and full charging current to the tablet and gives the ESP32 power only.
- 1 right-angle micro-USB lead for the tablet, and a USB-C lead for the ESP32.
- 2 low-profile wall screws with heads 2.2 mm or less, with anchors. Space them 168 mm apart, level.

## Oak insert

The board is 47.5 x 150 mm and 7.9 mm (5/16 in) thick, with the grain running the long way.
1. Plane and sand a board to 7.9 mm.
2. Cut it to 47.5 mm wide (the pocket is 48.5 mm, so there is 0.5 mm each side for seasonal movement across the grain) and 150 mm long.
3. Round all four corners to a 3.2 mm radius (a 1/4 in router bit or a template).
4. Drill the shaft hole, 7.4 mm, on the centre line, 75 mm from each end.
5. Set a 1.5 mm (1/16 in) straight bit 3.0 mm deep. Route 9 slots along the grain, 4.5 mm apart, the middle one on the centre line. Each slot is 134 mm long, stopping 8 mm short of both ends, with round ends.
6. The three middle slots stop short of a plain land: nothing is cut within 8 mm of the shaft hole centre (4.3 mm of bare wood around the hole). Use a clamped stop block.
7. Sand, finish with oil, let it cure before fitting.

## Wiring

The encoder's common pin goes to ground, and its A and B pins and the push switch each go to a free ESP32 pin. The firmware picks the pins and turns on the internal pull-ups. Keep the wires under the oak, clear of the springs.

## Assembly order

1. Press the inserts into the frame, the bracket and the cradle with a soldering iron.
2. Button: lay the pin in the cavity on the back of the frame at its right end, rod through the small hole. Drop a spring on the plunger stem, put the plunger in from the top with the flat tooth towards the pin, then fit the ring with its two screws. Press it once to check it springs back.
3. Fit the pin return spring on the pin rod before the pin goes in.
4. Stick the foam: 2.5 mm strips on the tablet's front border at both short ends and the bottom, pads in the recess behind the barrel, pads on the four pillars behind the slab, pads on the bracket under the oak, and a pad on each of the two left end ribs. Every pad except the end-rib pads sits in a 1.0 mm gap, so 1.5 to 2 mm tape squeezes to hold the tablet. The end-rib pads fill whatever gap is left at the tablet's left end (2.2 mm if the tablet is exactly 210 mm long), so stack tape until the tablet sits firmly against the right end.
5. Lay the tablet in face down. Fit the oak, then the encoder through the oak, then its nut and the bracket.
6. Put the ESP32 in the cradle and screw the cradle to the plate. Connect the encoder and the splitter.
7. Plug the right-angle lead into the tablet, close the back plate with the 19 + 4 screws, press the knob on and tighten the grub screw.
8. Hang the unit on the two wall screws and feed the power cable through the bottom notch.

## To check on the real tablet

- The tablet's edge-on shape comes from the desk test stand's fit prints, not from Lenovo. If a fit print against the real tablet shows the barrel or back is thicker than below, the 1.0 mm foam gaps are the margin.
- The power button and headphone jack are taken to sit on the barrel's axis, which moved 1.4 mm down and 1.4 mm back with the larger barrel.
- The micro-USB port and the power button positions come from photos.
- The power pin moves 1.4 mm for a 3 mm press (0.4 mm gap, 1.0 mm into the button). Check the real button's travel and the pin tip against it before closing the back plate.
- The front camera and light sensor sit under the top rail and the 3 mm lip. Confirm the sensor still sees through the opening.
- Speaker slots over the barrel ends should line up with the grilles.
