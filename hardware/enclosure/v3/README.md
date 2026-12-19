# Wall enclosure for the Lenovo Yoga Tab 3 8 (version 3)

A dark grey printed frame holds the tablet behind a tight window with a 45 degree bevel, so only the lit display shows, with a strip of oak and one 37 mm knurled aluminium knob set into it on the right. The knob turns smoothly with no steps, damped by grease, on two ball bearings, and the whole knob presses in 0.6 mm to click. A magnetic angle sensor (AS5600) reads it, and an ESP32-C3 SuperMini sends the encoder inputs (turn left, turn right, click) to the tablet. A small round cap on the top edge presses the tablet's own power button. The whole unit hangs on two wall screws. Total depth from the wall to the front face is 30.8 mm, and the knob stands another 17.3 mm proud of that.

Front is z = 0 at the glass, x runs right, y runs up. The frame, back plate and every part below are in `print\` already turned to their print orientation.

## Premium face (18 Dec 2026)

Four small changes make the unit look like a finished product rather than a hobby print, made by `src/premium_face.py` (applied after `premium_knob.py`). The speaker grilles are now a fine, even hexagonal pattern of 1.2 mm holes on a 1.9 mm pitch, 100 holes and about 113 mm2 open per side, in place of the coarse 2 mm dots. They are mirror images about the screen's centre, at x +-93.3 (moved in 1.2 mm to clear the power button block). The light sensor keeps its 3 mm hole, but its countersink is only 0.3 mm, so it reads as a small crisp dot, not a camera lens. The back plate's edge is recessed 3.5 mm in from the frame outline (2.2 mm along the top, where the top screw counterbores are), with a 45 degree slope out to a 1.2 mm rim, so the frame throws a shadow line on the wall and looks like it floats. The slope means the plate still prints flat on its wall face with no supports. The top edge vents are now 31 identical slots at an even 6 mm pitch, moved 4.5 mm towards the front so they clear the four screw pads, with the same open area (325 mm2). The bottom row is unchanged, because its gaps are the screw bosses, which can't move. The knob also shrank to 37 mm so it sits inside the oak (see below). The picture is `renders/ledger-wall-render.png`, made by `renders/render_wall.py` in Blender.

## Premium damped knob (18 Dec 2026)

The EC11 encoder, its bracket and the 33 mm knob are gone. In their place is a damped knob unit with no detents, made by `src/premium_knob.py` (applied after `power_button.py`). The pictures are `renders/premium-knob-front.png` and `renders/premium-knob-section.png`.

**What shows.** A 37 mm aluminium knob, 16 mm tall, with 80 straight knurl grooves and 0.6 mm and 0.4 mm chamfers. It sits inside the 42 mm oak window with 2.5 mm of oak showing on each side, centred on the oak at the old axis (x 158.5, y 4.675), and stands 1.3 mm above the frame's front face (3.8 mm above the oak). Its grub screw faces the floor, out of sight.

**How it feels.** Under the knob is a ring groove that runs round a fixed printed grease collar with a 0.3 mm gap on each side, filled with damping grease (Nyogel 767A). The collar keys into the housing with two tabs, so it can't turn with the knob. Two small grooves in the collar stop grease creeping into the bearing or out under the knob.

**Behind the oak.** A printed housing, 41 mm across (with a flat on its right side for the USB-C lead) and 15 mm deep, sits where the bracket was. Its 15 mm boss goes through a 15.9 mm (5/8 in) hole in the oak and stands 1.3 mm proud of it. It holds two MR106ZZ bearings (6 x 10 x 3) either side of a 5.1 mm web. The bottom bearing sits firmly against the web's back face. The top bearing floats on a wave washer on the web's front face, so pressing the knob down squeezes the washer and preloads both bearings. A 6 mm stainless steel shaft carries the knob at the front and an aluminium magnet hub at the back. Between them, a 3.5 mm brass spacer bears on the top bearing's inner ring. The 6 x 2.5 mm diametric magnet sits 1.0 mm above the AS5600 chip, with 1.0 mm of aluminium between it and the shaft end. The AS5600 board is glued forward into a recess in the housing's back face, over the old pin relief. It bears only on a 1.75 mm ledge round its edge, with 1.25 mm of room over the rest of it for its small parts, and its back sits 0.1 mm inside the housing's back face.

**Click.** The whole knob unit presses in to click, like the old EC11. The housing is not screwed down. It slides on two 4.5 mm guide pins printed on the back plate, 16 mm above and below the axis, which also stop it turning. They run 12.4 mm into 5 mm holes, long enough that a press out at the knob's rim does not jam, and a smear of PTFE grease helps. Two springs (the same 6 mm spring as the power button) sit in pockets in the housing, over the pins, and push it forward against the back of the oak, about 2 N in all, which also holds the oak against the frame lip. In place of the oak's four foam pads, the housing itself holds the oak. Pressing the knob pushes the whole unit back 0.6 mm until the housing's back face lands on the back plate. On the way, the back of the AS5600 board presses a 6 x 6 mm tactile switch set in a pocket in the back plate, right on the knob's axis, so the press is straight and nothing tilts. The switch starts 0.35 mm below the board, so a full press moves its button 0.25 mm, within its travel, and the back plate takes the push, not the switch. Where the unit rests depends on the oak's thickness, so that 0.35 mm is the margin: the knob still clicks if the oak is up to about 0.3 mm thinner or thicker than 7.9 mm. If it clicks too late or not at all, put a layer of tape under the switch; if the switch is pressed all the time, the oak is too thin. It takes about 4 N to click: the springs plus the switch. The magnet and the sensor move together, so a press doesn't read as a turn. The grease collar now sits on the end of the housing's boss (located by a spigot in the bearing pocket and turned against by two tabs) and moves with it, 1.3 mm clear of the oak.

**Fixing.** The bracket's four screw holes in the back plate are gone. The shell's ESP32 and cradle stay and read the AS5600. Its wires leave through a channel in the housing's back. The ESP32's USB-C lead now runs round the housing, close to the pocket's right wall (x 180.45).

**Checked in the model.** At rest there are no overlaps. A slider joint, "Knob press", moves the housing and everything in it back 0.6 mm. Pressed, the only overlap is the switch button pushed in 0.25 mm, which is the click. The housing's back face lands on the back plate, the knob still clears the frame face by 0.7 mm, the collar clears the oak by 0.5 mm, and the sensor wires clear their channel by 0.2 mm. The springs are drawn at their rest length, so they show overlap when pressed. The tightest running gaps are 0.015 mm (knob bore on the shaft), 0.15 mm (magnet hub to the bottom bearing), and 0.3 mm (the grease gaps and hub to housing). At rest, a revolute joint, "Knob rotation", turns the shaft and everything on it through a full turn with no contact with any still part. The USB-C lead comes within 0.2 mm of the housing and touches the pocket wall, so dress it there.

**Not checked.** The MR106ZZ, magnet and AS5600 board sizes are typical values, not measured. A 23 x 23 mm AS5600 board is assumed. The wave washer (about 7.8 x 9.9 mm, 0.8 mm working height, a bearing preload spring for 10 mm bearings) is the part most likely to need a substitute. The printed fits, the 0.3 mm grease gap and the sliding fit on the guide pins (0.25 mm a side as drawn, less as printed) need a test print. Before printing, a printability review found the parts print without supports, apart from the board recess ceiling in the knob housing, a 23.5 mm bridge that may sag a little, which the 1.25 mm of room over the board allows for. The click force depends on the switch you buy: 160 gf (1.6 N) switches give about 4 N in all, and 260 gf ones about 5 N. A turned collar holds the gap better.

## Design overhaul (18 Dec 2026)

**The screen window fits.** On 18 Dec 2026 Graham fitted the real tablet into a white test print of the frame, with the calibration image showing, and found the window right, so `scr_cx` and `scr_cy` stay as they are. **The light sensor hole is still unconfirmed.** `sens_x` and `sens_y` are placeholders taken from the old Fusion model. Before the final print, check that covering the hole drops the tablet's light reading.

The look of the unit was reworked on 18 Dec 2026 for a quieter face. The scripts are in `src\` and were applied in this order: `taller_frame.py`, `front_face.py`, `edges_back.py`, `power_button.py`. Everything is in the model and the print STLs.

**Taller frame.** The frame and back plate are 9 mm taller, all at the bottom (parameter `bottom_ext`). They are now 303.5 x 174 mm, the frame 26 mm deep and the plate 19.9 mm as printed. The new bottom band is hollowed from the back, with a 2.5 mm outer wall. Both parts still fit the K2 Plus bed. The extra height balances the margins round the face now that the window is tight.

**Oak.** The board is now plain, with no routed slots, and 159 mm long (47.5 x 159 x 7.9). The pocket and the oak window grew 9 mm at the bottom, and the oak window corners are now R4.5, concentric with the frame's R14 corners. The encoder, knob, bracket and the plate's bracket holes moved 4.5 mm down, so the encoder axis is at x 158.5, y 4.675 and the knob stays centred on the board. The shaft hole is on the board's centre line, 79.5 mm from each end.

**Front face.**
- The tall groove beside the oak is gone.
- The screen window is tight so only the lit display shows. It is 171.3 x 106.7 mm at the glass with R1 corners, which hides 0.5 mm of the active area (172.3 x 107.7 mm) on each side. A 45 degree bevel runs over 3.3 mm of the lip's 4 mm, so the window is 177.9 x 113.3 mm at the front face, with R4.3 corners.
- A 3 mm hole for the light sensor has a 45 degree countersink, 5 mm across at the face. The wall dims itself from the tablet's light sensor, so the hole is needed.
- The speaker slots became round-hole grilles: 39 holes of 2.0 mm on a 2.8 mm staggered pitch per side, 122.5 mm2 open (the slots were 152 mm2).
- The front edge is a 1.5 mm chamfer plus a 3 mm round, in place of the 4 mm chamfer plus 7 mm round.

**Edges and back.**
- The six notched vents on each long edge became 31 slots per edge, each 1.5 x 7 mm at 4 mm pitch, on the wall half of the edge. The open area is the same, 325 mm2 per edge.
- The back plate has a 2 mm, 45 degree chamfer round its wall face, which puts the seam in shadow.
- To make room for the chamfer the four top screws moved from y 87.675 to 85.1. They now go into 5 mm deep pilots on small pads, and they are M3 x 6 self-tapping screws (they were M3 x 10; M3 x 8 would bottom out).
- The power cable now runs in a 5.6 x 5.6 mm channel in the back plate's wall face, from the cable entry hole down to the bottom edge, hidden behind the unit. The bottom-edge notch is gone.

**Power button.** The screwed-on ring is gone. Only a 7.4 mm round cap shows, 1.0 mm proud of the top face, in a 14 mm, 45 degree finger dimple. A flat printed retainer fork (PLA, 12.2 x 14 x 1.8 mm, printed flat) slides in from the back through a slot in the top wall and into a groove under the cap. The back plate traps the fork, so it needs no screws. The press stroke is still 3.0 mm for 1.4 mm of pin travel, and the rest gap is 0.45 mm. The plunger prints cap down and is 7.4 x 7.4 x 25.1 mm. The two M3 x 8 ring screws are no longer needed. Whether a fingertip reaches the full press in the dimple is untested. If not, a fingernail or a pen tip works.

**Pictures.** The pictures in `renders\` were made before this overhaul and show the old look, and the split frame from before 18 Dec 2026 as well.

## Finish

The frame and back plate are to be printed in dark grey PETG carbon fibre and possibly painted. Painting gives the best result, because the bed-side front face never matches the layered sides when left raw. Left raw, PETG carbon fibre looks best printed on a textured plate.

For paint, print the frame on a smooth plate, then:
1. Wet-sand with 220 grit. Dry sanding gums up PETG.
2. Scuff the surface and apply a plastic adhesion promoter, because paint grips PETG worse than PLA.
3. Spray 2 to 3 coats of high-build filler primer.
4. Wet-sand with 320, then 400, on a block so the bevel edges stay crisp.
5. Spot-fill any pits and prime again.
6. Wet-sand with 600.
7. Spray 2 to 3 light coats of a warm charcoal such as RAL 7022 Umbra grey.
8. Finish with a matte to eggshell clear, about 10 to 20 gloss units. Avoid soft-touch coatings, which go sticky. A 2K clear needs an organic-vapour respirator.

## One-piece frame and back plate

On 18 Dec 2026 the frame and the back plate became single parts. They had each been printed in two halves to fit the old printer's bed, and the Creality K2 Plus has a 350 x 350 x 350 mm build volume. The printed seam pins on the frame, the two small grooves on the front face at the centre line that hid the frame seam, and the lap tabs on the back plate are gone. Everything else (fit, screws, inserts, button, foam, oak) was unchanged by this step. The split version's command list and STLs are in `..\backup-2026-12-18-before-split-removal\`, and `src\one_piece.py` makes the change to the earlier command list. The frame is 303.5 x 174 mm, which takes up most of the bed's 350 mm length, so centre it and keep any brim or purge line within the roughly 23 mm left at each end.

## Extra room at the left end

On 18 Dec 2026 the pocket grew 2 mm longer, because the real tablet was slightly too tight end to end. All of the extra room is at the left end. The right end stays registered to the tablet's power button, because the power pin only moves 1.4 mm when pressed. The left ribs, the pocket's left wall, the two left screw bosses and the back plate's recess behind the barrel all moved 2 mm left, so the left wall is now 6 mm thick instead of 8. A foam pad on each left rib holds the tablet against the right end. The model fits a tablet from 210 up to 212 mm long, checked with a 212 mm dummy. The parameter is `end_clr`, and `src/end_clearance.py` makes the change.

The two right end ribs were cut down on 18 Dec 2026, because on the first test print they stopped the tablet swinging in and had to be snapped off. They now reach back only to the tablet's edge at each rib, plus 1 mm (back faces at z -8.63 for the upper rib and z -6.91 for the lower one, the front end still joined to the lip), and each has a 2 mm 45 degree lead-in on its back edge on the tablet side. `src/short_end_ribs.py` makes the change, run after `premium_face.py`.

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

Each part's STL is in `print/`, already laid on its print face. `print/printed-parts.3mf` holds all of the model's printed parts in one file, each laid on its print face, ready to arrange in the slicer. The window test strip is a separate STL.

Print the frame and back plate in PETG (carbon fibre PETG is planned), because the tablet gets warm while it charges. PLA is fine for the small parts. 0.2 mm layers, 4 walls, 25 percent infill. No supports anywhere.

| Part | Count | Material | Print orientation | Rough size (mm) |
|---|---|---|---|---|
| Frame | 1 | PETG | front face down | 303.5 x 174 x 26 |
| Back plate | 1 | PETG | outer (wall) face down | 303.5 x 174 x 19.9 |
| Knob housing | 1 | PETG | back face down, boss up | 40 x 41 x 24.2 |
| Grease collar | 1 | PETG or PLA | ring top down | 30 x 30 x 10.5 |
| ESP32 cradle | 1 | PLA | base down | 23.4 x 27.9 x 11.2 |
| Power pin | 1 | PLA | lying flat on its side | 19 x 10.2 x 4 |
| Power button plunger | 1 | PLA | cap down, stem up | 7.4 x 7.4 x 25.1 |
| Power button retainer | 1 | PLA | flat | 12.2 x 14 x 1.8 |
| Window test strip | 1 | PLA or PETG | front face down | 220 x 158 x 4 (print first, to check the window) |

The frame and the back plate need a bed of at least about 310 x 180 mm.

The frame prints front-down so the visible face comes off the bed and the 23 mm lip over the tablet's top barrel is a first layer, not a bridge. The boss under each screw hole has a 45 degree web to the wall so it prints without support. The web on the left boss at y 35 has its top cut flat to clear the tablet's back, which leaves a 2.6 mm ledge off the wall: it prints without support but may droop slightly, and nothing touches it.

The back plate has a 20.5 mm wide, 2.85 mm deep recess across the inside face behind the tablet's barrel, so the plate is 1.95 mm thick there. It is on the top side as printed, so it needs no support.

## Bought parts

- 1 ESP32-C3 SuperMini.
- 1 AS5600 magnetic angle sensor board (modelled 23 x 23 mm) and 1 diametric magnet, 6 x 2.5 mm, usually sold with it.
- 2 MR106ZZ bearings (6 x 10 x 3 mm).
- 1 wave washer for preload, about 7.8 mm inside and 9.9 mm outside, 0.8 mm working height. It must bear only on the bearing's outer ring.
- 1 piece of 6 mm ground 303 or 316 stainless steel rod (non-magnetic, so it doesn't disturb the sensor's magnet), 32.1 mm long, with two 0.5 mm flats: one 8.7 mm long at the front for the knob, one 3.2 mm long at the back end for the hub, at right angles to each other as modelled.
- 1 knob, turned from aluminium to the model (37 mm across, 16 mm tall, ring groove underneath, 6.03 mm blind bore, M3 tapped hole facing down).
- 1 magnet hub, turned from aluminium (12 mm across, 6.8 mm long, plus a 7.2 mm boss 0.3 mm tall, 6 mm blind bore, 6 mm magnet pocket, M2.5 tapped hole).
- 1 brass spacer, 3.5 mm long, cut from 7 mm outside, 6 mm inside brass tube.
- 1 M3 x 4 grub screw (knob), driven down its 15.5 mm hole with a long 1.5 mm hex key, and 1 M2.5 x 4 grub screw (hub).
- Damping grease, Nyogel 767A (a few grams).
- 1 tactile switch, 6 x 6 mm, 4.3 mm tall, surface-mount style with its legs bent flat (or cut short) so it sits in the 6.3 mm pocket, about 160 gf.
- 15 M3 heat-set inserts, 5.7 mm long (13 in the frame, 2 in the ESP32 cradle).
- 15 M3 x 8 button-head screws (back plate into those inserts).
- 4 M3 x 6 self-tapping screws (back plate into the top edge of the frame).
- 4 compression springs, 6.0 mm outside diameter, 0.4 mm wire, 8 mm free length, about 0.35 N/mm. The same spring is used for the button return, the pin return and the two knob springs.
- 3.0 mm dowel pins: optional. The alignment pins are printed, but a steel dowel can replace one if it snaps.
- Foam tape, 1.5 to 2 mm thick.
- 1 USB splitter that passes data and full charging current to the tablet and gives the ESP32 power only.
- 1 right-angle micro-USB lead for the tablet, and a USB-C lead for the ESP32.
- 2 low-profile wall screws with heads 2.2 mm or less, with anchors. Space them 168 mm apart, level.

## Oak insert

The board is 47.5 x 159 mm and 7.9 mm (5/16 in) thick, with the grain running the long way. It is plain, with no routed slots. Rift-sawn white oak is recommended.
1. Plane and sand a board to 7.9 mm.
2. Cut it to 47.5 mm wide (the pocket is 48.5 mm, so there is 0.5 mm each side for seasonal movement across the grain) and 159 mm long.
3. Round all four corners to a 3.2 mm radius (a 1/4 in router bit or a template).
4. Drill the knob hole, 15.9 mm (5/8 in Forstner bit), on the centre line, 79.5 mm from each end.
5. Sand, finish with a non-yellowing oil such as Osmo Polyx-Oil 3044 Raw (plain oil turns orange), and let it cure before fitting.

## Wiring

The AS5600 runs on 3.3 V from the ESP32. Wire VCC, GND, SDA and SCL to the ESP32 (DIR to ground for clockwise counting). The firmware reads the angle and turns it into turn-left and turn-right steps. The wires leave the housing through the channel in its back and run up to the cradle. Keep them clear of the springs.

The click switch wires to a spare GPIO on the ESP32 and to ground, with the internal pull-up on, just as the EC11's switch did, so click and double-click work as before. Its two wires run out of the switch pocket along a 2 x 1.7 mm channel in the back plate. The firmware should ignore turn steps for about 100 ms after a press starts, in case the knob is nudged while being pushed, and for about 100 ms after it is let go.

## Assembly order

1. Press the inserts into the frame and the cradle with a soldering iron.
2. Button: lay the pin in the cavity on the back of the frame at its right end, rod through the small hole. Drop a spring in the bore and put the plunger in from the top with the flat tooth towards the pin. Press it down at least 3 mm, slide the retainer fork in from the back through the slot in the top wall so it sits in the groove under the cap, then release. The back plate traps the fork later. Press the cap once to check it springs back.
3. Fit the pin return spring on the pin rod before the pin goes in.
4. Stick the foam: 2.5 mm strips on the tablet's front border at both short ends and the bottom, pads in the recess behind the barrel, pads on the four pillars behind the slab, and a pad on each of the two left end ribs. Every pad except the end-rib pads sits in a 1.0 mm gap, so 1.5 to 2 mm tape squeezes to hold the tablet. The end-rib pads fill whatever gap is left at the tablet's left end (2.2 mm if the tablet is exactly 210 mm long), so stack tape until the tablet sits firmly against the right end.
5. Build the knob unit on the bench. Press the bottom bearing into the housing from the back until it sits against the web. Turn the housing over, drop the wave washer into the boss from the front, then slide in the top bearing on top of it. Glue the magnet into the hub. Push the shaft in from the front until it bottoms in the hub. Tighten the hub's M2.5 grub screw on the shaft's back flat through the access hole in the side of the housing.
6. Wire the AS5600 board, fix it in the housing's back recess with a little double-sided tape or a dab of hot glue at the edges (keep the middle of its back clear for the switch), and lead the wires out through the channel. Solder two wires to the switch, set it in the back plate's pocket with a drop of glue under it, and lay its wires in the channel.
7. Lay the tablet in face down, with the frame raised on two blocks at least 25 mm high so the shaft, which sticks 15 mm out of the front, clears the table. Fit the oak, then the knob unit from behind, with its boss through the oak's hole. Drop a spring into each of the two spring pockets in the housing's back.
8. Put the ESP32 in the cradle and screw the cradle to the plate. Connect the sensor and the splitter.
9. Plug the right-angle lead into the tablet. Close the back plate with the 15 + 4 screws, guiding the pins into the springs and the housing's holes. Press the knob boss from the front: it should move in and click, and spring back.
10. From the front, drop the grease collar over the shaft so its spigot sits in the boss and its tabs in the boss's slots. Grease both walls of its ring. Slide the brass spacer on, then the knob. Press the knob down firmly to squeeze the wave washer, and tighten its grub screw on the flat. The knob should sit 1.3 mm off the face and turn with no play.
11. Hang the unit on the two wall screws and feed the power cable through the cable entry hole and down the channel in the back plate to the bottom edge.

## To check on the real tablet

- Measure the real AS5600 board, bearings and magnet before printing the knob housing. The board recess is 23.5 x 23.5 mm.
- Check the click feels crisp. If it feels mushy, the guide pins are too tight: ream the housing's holes to 5.1 mm and add a smear of PTFE grease. If the knob rattles, add a turn of tape round each pin.

- The screen window was confirmed by a test print on 18 Dec 2026. Still to do: confirm the light sensor sees through its hole, and set `sens_x` and `sens_y` if it does not.
  - Found on 18 Dec 2026, without calipers. Lenovo's service manual gives the tablet as 210 x 146 mm, and 3 to 7 mm thick. It gives no screen position and does not show the light sensor. Nor does iFixit's main board guide.
  - A straightened photo of the tablet showing a white line on its edge pixels gave these margins from the glass edge to the screen, with the tablet hanging barrel up: right (USB) end 20.3, left (logo) end 20.0, bottom (thin edge) 9.7, top (barrel) about 28, all ±0.5 mm. The photo read the length as 212.6 mm against Lenovo's 210, so the ends are probably about 19.0 and 18.7, close to the model's 18.85. The bottom margin may be as low as about 8.5, against the model's 10.0, so measure it.
  - Light sensor: in a fingertip test with the reading logged over adb, a fingertip read 0 lux somewhere in the first sweep, but the spot was not pinned down. Not it: the middle of the right end's border (only a partial dip), that border near the barrel, the same border near the bottom corner, the middle of the left end's border. Not yet tried: the black strip between the screen and the barrel, the barrel's front face, the bottom border.
  - The tablet has no front camera, only the rotating one in the barrel.
  - A plain photo shows the micro-USB plug about 35 to 38 mm from the barrel edge, against 25 mm in the model. Check the plug and its cable path before printing.
  - With a tight window the tablet must sit in a fixed place. It can move about 3 mm up and down in the pocket, so add foam above the barrel to hold it on the pocket floor, as the left-end foam holds it against the right end.
- Check that the Yoga Tab 3 8's speakers really sit under the two round-hole grilles.
- Check that a fingertip reaches the full 3 mm press in the power button's dimple.
- The tablet's edge-on shape comes from the desk test stand's fit prints, not from Lenovo. If a fit print against the real tablet shows the barrel or back is thicker than below, the 1.0 mm foam gaps are the margin.
- The power button and headphone jack are taken to sit on the barrel's axis, which moved 1.4 mm down and 1.4 mm back with the larger barrel.
- The micro-USB port and the power button positions come from photos.
- The power pin moves 1.4 mm for a 3 mm press (0.4 mm gap, 1.0 mm into the button). Check the real button's travel and the pin tip against it before closing the back plate.
- The front camera sits under the top rail and the lip. The light sensor now has its own 3 mm hole, so confirm it sees through that hole once its position is measured.
