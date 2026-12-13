package com.example.todowallapp.ui.theme

import androidx.compose.ui.graphics.Color

// "Coral grouped" palette. Dark mode is warm-grey surfaces with a coral accent and
// amber urgency. Light mode is a warm-grey screen with white cards and a deep coral accent.

// SURFACES - Warm dark greys (slight red-brown cast, never blue)
val SurfaceBackground = Color(0xFF15110F)     // Warm near-black base
val SurfaceCard = Color(0xFF2A2220)           // Card surface (focus fill)
val SurfaceElevated = Color(0xFF352C29)       // Elevated overlays
val SurfaceBlack = Color(0xFF0A0A0A)          // Sleep mode / deepest
val SurfaceExpanded = Color(0xFF211A18)       // Nested/expanded surface

// TEXT - Warm grey hierarchy
val TextPrimary = Color(0xFFF3EAE6)           // Primary text
val TextSecondary = Color(0xFFC2B5AF)         // Secondary text
val TextMuted = Color(0xFF9A8C86)             // Muted text
val TextDisabled = Color(0xFF6E625D)          // Disabled/completed text
val AmbientText = Color.White                 // Ambient mode (unchanged)

// ACCENTS - Coral primary, blush/coral tints for content and fills, sage for plan blocks
val AccentPrimary = Color(0xFFFF8A6F)         // Coral focus/action accent
val AccentSubtle = Color(0xFF4A2118)          // Deep coral tint, used as a fill behind content
val AccentWarm = Color(0xFFFFB4A2)            // Light coral for completed/structural warmth (text, icons, lines)
val PlanAccent = Color(0xFFA8D5BA)            // Soft sage green for day organizer plan blocks

// URGENCY - Amber tones for due date urgency (coral stays the accent, so urgency is amber)
val UrgencyOverdue = Color(0xFFF2C06B)          // Bright amber for overdue
val UrgencyDueToday = Color(0xFFD9B376)         // Muted amber for due-today
val UrgencyDueSoon = Color(0xFFB8A88A)          // Very subtle warmth for due-soon
val UrgencyOverdueSubtle = Color(0xFF4A3818)    // Dark amber-brown background for overdue badges

// STATES - Minimal, using only accent color variations
val StateSubtle = AccentPrimary.copy(alpha = 0.15f)    // Very subtle backgrounds

// STRUCTURE - Warm borders
val BorderColor = Color(0xFF4A3F3B)           // Card border
val DividerColor = Color(0xFF3A302C)          // Subtle divider

// CONNECTIVITY - Sage, because a coral "online" dot would read as an alert
val ConnectivityOnline = PlanAccent.copy(alpha = 0.6f)

// LIGHT MODE SURFACES - Warm grey screen, white cards
val LightSurfaceBackground = Color(0xFFF4EEEB)
val LightSurfaceCard = Color(0xFFFFFFFF)
val LightSurfaceElevated = Color(0xFFF3EDEA)
val LightSurfaceExpanded = Color(0xFFF9F4F2)
val LightSurfaceBlack = Color(0xFFE6DFDB)

// LIGHT MODE TEXT - Warm dark, not pure black
val LightTextPrimary = Color(0xFF1C1715)
val LightTextSecondary = Color(0xFF6E625D)
val LightTextMuted = Color(0xFF8F837E)
val LightTextDisabled = Color(0xFFB5ABA6)
val LightAmbientText = Color(0xFF1C1715)

// LIGHT MODE ACCENTS - Deep coral in daylight
val LightAccentPrimary = Color(0xFFB83E25)    // Deep coral for contrast on light backgrounds
val LightAccentSubtle = Color(0xFFFFE2D9)     // Blush, used as a fill behind content
val LightAccentWarm = Color(0xFF8A2C19)       // Dark coral for completed/structural warmth (text, icons, lines)
val LightPlanAccent = Color(0xFF4F7A3F)       // Deeper sage green for light mode day organizer

// LIGHT MODE URGENCY - Richer amber in daylight
val LightUrgencyOverdue = Color(0xFF9A5B00)
val LightUrgencyDueToday = Color(0xFFB47A1E)
val LightUrgencyDueSoon = Color(0xFF9A8B6B)
val LightUrgencyOverdueSubtle = Color(0xFFF6E3C8)

// LIGHT MODE STATES
val LightStateSubtle = LightAccentPrimary.copy(alpha = 0.12f)

// LIGHT MODE STRUCTURE
val LightBorderColor = Color(0xFFD2C4BD)     // Quietly visible card edge on the F4EEEB page
val LightDividerColor = Color(0xFFDDD2CC)

// LIGHT MODE CONNECTIVITY
val LightConnectivityOnline = LightPlanAccent.copy(alpha = 0.6f)

// SCRIM - The dim behind voice and planning overlays. Same in both themes, so text drawn
// straight on it uses its own light tokens instead of the theme text colours.
val Scrim = Color.Black.copy(alpha = 0.75f)
val OnScrim = Color(0xFFF3EAE6)
val OnScrimMuted = Color(0xFFC2B5AF)

// TEXT ON AN ACCENT FILL - Dark brown on light coral, white on deep coral
val OnAccent = Color(0xFF3A0F05)
val LightOnAccent = Color(0xFFFFFFFF)

// DANGER - Destructive text and icons (Remove, Sign out). A rose-red, kept well away from the coral
// focus accent so a destructive row never reads as focused. The old FF8A80 sat at hue 5 degrees,
// next to coral FF8A6F at 11. Dark FF7591 is hue 348: 5.32:1 on SurfaceElevated 352C29 and 6.09:1
// on SurfaceCard. Light was B0174E (hue 338), which on the tablet still read close to the deep
// coral B83E25 when Sign out was focused (coral edge and fill, label in danger). Light 8A1C62 is a
// darker, cooler berry at hue 322, well apart from coral at 10 and much darker: about 8.7:1 on
// white cards and over 7:1 on the focused row's coral tint. Callers also add an icon, so colour is
// never the only signal.
val Danger = Color(0xFFFF7591)
val LightDanger = Color(0xFF8A1C62)
