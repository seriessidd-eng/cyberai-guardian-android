# CYBERAI Guardian — Design System & Live Avatar Spec

> Status: v1 implementation spec (applied to `com.cyberai.guardian`).
> Palette direction requested by the owner: **maroon primary + sharp premium accents**.
> Benchmark: Meta Muse — out-classed on depth of information, evidence, and control.

---

## 1. Color system

### Core surfaces
| Token | Hex | Use |
|---|---|---|
| `app_bg` | `#0A0710` | app background (near-black plum) |
| `panel_bg` | `#120C1A` | full-screen panels / tab surfaces |
| `card_bg` | `#1A1124` | cards, list rows, inputs |
| `card_bg_hi` | `#22162E` | pressed / hovered card |
| `border` | `#2C1D3A` | 1dp card + input strokes |
| `border_hi` | `#4A2C57` | focused / active stroke |

### Maroon primary
| Token | Hex | Use |
|---|---|---|
| `maroon_deep` | `#3B0A1C` | gradient start, avatar glow base |
| `maroon_mid` | `#6B0F2A` | primary button fill |
| `maroon_bright` | `#A31338` | primary accent, active tab, progress |
| `maroon_glow` | `#E23B5E` | live state, avatar rim highlight, focus ring |

### Sharp premium accents
| Token | Hex | Use |
|---|---|---|
| `champagne` | `#E8CFA0` | premium metal: avatar rim light, mono metadata |
| `rose_gold` | `#D9A08C` | avatar skin base / warm highlight |
| `steel` | `#8FA3B8` | secondary text on dark, hair sheen |
| `plum_light` | `#C3B2C9` | secondary text |
| `ink` | `#2A1526` | darkest accent for icon strokes on light chips |

### Semantic
| Token | Hex |
|---|---|
| `success` | `#35C08A` |
| `warning` | `#E8A33D` |
| `danger` | `#E2435A` |
| `info` | `#6FA8DC` |
| `text_primary` | `#F5EEF6` |
| `text_secondary` | `#C3B2C9` |
| `text_tertiary` | `#8A7A92` |

### Avatar-specific
| Token | Hex | Use |
|---|---|---|
| `av_skin` | `#E8C3AE` | face base |
| `av_skin_shadow` | `#C99787` | jaw/neck shadow |
| `av_iris` | `#5B1E3C` | iris (deep plum, maroon family) |
| `av_iris_rim` | `#E23B5E` | iris outer ring |
| `av_pupil` | `#140A12` | pupil |
| `av_hair` | `#241229` | hair mass |
| `av_hair_hi` | `#3A2145` | hair sheen arc |
| `av_lip` | `#8E2740` | lips |
| `av_lip_dark` | `#5C1526` | mouth interior |
| `av_glow` | `#A31338` | radial glow behind head |
| `av_rim` | `#E8CFA0` | champagne rim light |

**Contrast:** `text_primary` on `app_bg` ≈ 15:1, `text_secondary` ≈ 8:1, `text_tertiary` ≈ 4.8:1
(decorative only). `app_bg` with `champagne` ≈ 9:1. `maroon_bright` with white text ≈ 5.6:1 —
use `app_bg` text on maroon fills instead.

---

## 2. Live avatar spec (Canvas, 280dp square)

Geometry, all values in dp on a 280×280 canvas, origin top-left:

- Head center `(140, 132)`, head ellipse `rx 82`, `ry 94`.
- Jaw: path from `(62,150)` cubic to `(140,236)` to `(218,150)` — tapered chin, radius ≈ 96.
- Neck: rect `x 118..162`, `y 210..250`, skin with `av_skin_shadow` at 30% alpha.
- Shoulders: path arc, top edge `y 250`, span `x 28..252`, fill `card_bg_hi` with a 3dp
  `maroon_mid` collar line.
- Hair: mass path covering the crown `(56,108)` → arc over `(140,20)` → `(224,108)`, fill `av_hair`;
  sheen arc `champagne` @ 18% alpha, 6dp stroke, upper-left.
- Ears: ellipses `rx 10 ry 16` at `(58,136)` and `(222,136)`.
- Eyes: centers `(104,132)` and `(176,132)`.
  - Sclera ellipse `rx 17 ry 9.5`, fill `#F7F1F4`.
  - Iris circle `r 8.4`, fill `av_iris`, outer ring stroke `av_iris_rim` 1.6dp.
  - Pupil circle `r 3.6`, fill `av_pupil`.
  - Specular dot `r 2.2` at `(irisX-3, irisY-3)`, fill white @ 85%.
  - Upper lid: path arc covering top 45% of the eye; blink closes it to the eye center line.
- Brows: 2dp rounded strokes, `av_hair`, from `(88,110)` to `(120,106)` and mirrored.
- Nose: subtle path `(140,138) → (145,166) → (133,168)`, stroke `av_skin_shadow` 2dp, no fill.
- Mouth: center `(140,192)`, width `46`, rest height `4`, open height `4 + amp * 20`
  (`amp` = smoothed audio amplitude 0..1). Draw as rounded rect (`av_lip_dark` fill) with an
  `av_lip` upper/lower lip stroke, width 1.6dp.
- Glow: radial gradient centered `(140,128)`, radius `118`, `av_glow` @ 55% alpha → transparent,
  drawn first.
- Scanlines: 1dp horizontal lines every 6dp, `#FFFFFF` @ 6% alpha, clipped to the glow circle.
- Status ring: circle radius `122`, stroke 3dp, color by state; a 40° arc of `champagne`
  rotating (thinking) or a 2s pulse (approval).
- Rim light: 3dp arc stroke `av_rim` @ 70% alpha along the upper-left head edge.

### States
| State | Behavior |
|---|---|
| `idle` | breathing scale `1 + sin(t*1.6)*0.012`, head sway `sin(t*0.7)*2.2dp`, blink every 2.6–5.2s (120ms) |
| `listening` | outer pulse ring expanding 0→8dp every 1.4s, alpha 60→0 |
| `speaking` | mouth height from `amp`, head bob `sin(t*6)*1.8dp`, brow lift 1dp |
| `thinking` | iris darts between random points every 420ms, 40° `champagne` arc rotates at 90°/s |
| `approval` | ring switches to `warning`, pulses 1.6s, mouth flat, brows angled inward |

Amplitude smoothing: `amp = amp*0.65 + raw*0.35`, sampled every frame while `AudioTrack` plays;
raw = `min(1, getAmplitude()/12000)`.

### Pseudo-code (implementer-ready)

```java
// in onDraw(canvas), canvas already scaled so 1 unit == 1 dp
float t = uptimeMs / 1000f;
float amp = smoothedAmplitude;                 // 0..1 from AudioTrack
// 1) glow
paint.setShader(new RadialGradient(140,128,118,
        new int[]{0x8AA31338,0x00A31338}, null, Shader.TileMode.CLAMP));
canvas.drawCircle(140,128,118,paint); paint.setShader(null);
// 2) scanlines inside glow
paint.setColor(0x0FFFFFFF); paint.setStrokeWidth(1f);
for (float y = 10; y < 250; y += 6) canvas.drawLine(30,y,250,y,paint);
// 3) head
paint.setColor(0xFFE8C3AE);
canvas.drawOval(new RectF(58,38,222,226), paint);                 // rx82 ry94
Path jaw = new Path(); jaw.moveTo(62,150);
jaw.cubicTo(66,206,100,236,140,236);
jaw.cubicTo(180,236,214,206,218,150); canvas.drawPath(jaw,paint);
// 4) hair
paint.setColor(0xFF241229);
Path hair = new Path(); hair.moveTo(56,112);
hair.cubicTo(54,26,226,26,224,112);
hair.cubicTo(206,74,74,74,56,112); canvas.drawPath(hair,paint);
// 5) eyes (blink factor b = 1 open, 0 closed)
for (int s = -1; s <= 1; s += 2) {
    float ex = 140 + s*36, ey = 132;
    float h = 9.5f * b;
    paint.setColor(0xFFF7F1F4);
    canvas.drawOval(new RectF(ex-17,ey-h,ex+17,ey+h),paint);
    paint.setColor(0xFF5B1E3C); canvas.drawCircle(ex,ey,8.4f,paint);
    paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.6f);
    paint.setColor(0xFFE23B5E); canvas.drawCircle(ex,ey,8.4f,paint);
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(0xFF140A12); canvas.drawCircle(ex,ey,3.6f,paint);
    paint.setColor(0xE8FFFFFF); canvas.drawCircle(ex-3,ey-3,2.2f,paint);
    // lid
    paint.setColor(0xFFE8C3AE);
    canvas.drawOval(new RectF(ex-17,ey-h-1,ex+17,ey+1),paint); // covers when b<1
}
// 6) mouth
float mh = 4f + amp*20f;
paint.setColor(0xFF5C1526);
canvas.drawRoundRect(new RectF(117,192-mh/2,163,192+mh/2),mh/2,mh/2,paint);
// 7) status ring
paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(3f);
paint.setColor(stateColor); canvas.drawCircle(140,140,122,paint);
```

---

## 3. Type, spacing, components

- Type scale: display `20sp` bold, title `17sp` bold, body `13sp` regular, caption `11sp`,
  mono `11sp` (`champagne`, `monospace`).
- Grid: 4dp base; screen padding 16dp; card padding 12dp; card gap 8dp; card radius 12dp;
  button radius 10dp; chip radius 999dp; input radius 10dp.
- Cards: `card_bg` fill, 1dp `border` stroke, no shadow (premium = crisp stroke, not blur).
- Buttons: primary `maroon_mid` fill + `text_primary` label; accent `maroon_bright` fill;
  secondary `card_bg_hi` fill + `champagne` label; danger `#7F1D1D` fill + `#FCA5A5` label.
- Chips (agent selector): `card_bg` fill, `border` stroke, selected = `maroon_bright` fill +
  `text_primary`.
- List rows: 12dp padding, 12dp radius, 8dp vertical gap.
- Tables (evidence): header row `text_tertiary` 11sp caps, row separator 1dp `border` @ 40%.

---

## 4. Screen specs

**Connect** — headline "CYBERAI GUARDIAN" `champagne` 20sp bold, one-line explanation 13sp
`text_secondary`, server URL + access token inputs (mono for token), full-width primary button.
Premium detail: `champagne` 1dp top hairline across the sheet.

**Mission Control** — headline "What do you want Guardian to accomplish?" 17sp bold, one-line
sub-explainer 12sp, goal input (multiline-capable), agent chip row, primary "Run mission"
button, live run line (`run <id> · <phase>`) in `champagne` mono, result block on `card_bg_hi`,
recent missions as compact rows with agent + status chip + goal + result preview.

**Live Avatar** — 280dp avatar centered on `panel_bg`, state label in `champagne` mono under it,
two buttons (Speak latest reply / Ask & Speak), transcript on a `card_bg` block. Premium detail:
a `maroon_glow` vignette behind the avatar and the state ring always visible.

**Agent Fleet** — one card per agent: id in `champagne` bold, primary model + fallbacks in mono
`text_tertiary`, workspace path in mono 10sp, "Dispatch" secondary button. Premium detail:
each card carries a left 3dp `maroon_bright` spine so the roster scans like a console.

**Circle Room** — participant cards (You + Guardian), live agent presence rows from session
state, "Start screen share" button, invite code row. Empty state copy must be specific:
"No other participant has joined yet."

**Evidence & Gates** — approvals first (each with title, id, Approve/Deny), then the audit
trail as monospaced rows: `#seq  kind` then `action · status` then `agent · tool`.

---

## 5. Motion

| Motion | Duration | Easing |
|---|---|---|
| Tab switch (content fade) | 160ms | decelerate (`decelerate_interpolator`) |
| Button press (alpha 1→0.7→1) | 90ms | linear |
| Card entrance | 220ms, 24ms stagger per item | `overshoot` 1.2 |
| Avatar state change (ring color) | 240ms | linear crossfade |
| Blink | 120ms close + 60ms open | linear |
| Listening pulse | 1400ms loop | decelerate |
| Result block reveal | 200ms fade + 6dp rise | decelerate |

---

## 6. "Stronger than Muse" — 10 implementable cues

1. **Mission result attached to the run**, visible after a reload (Muse surfaces chat history;
   we surface outcomes).
2. **Live phase telemetry** (`preparing_workspace → starting_model → speaking`) — Muse shows a
   spinner; we show the pipeline.
3. **Visible specialist fan-out** — every agent's model, fallbacks and workspace on the card.
4. **Approval history as a first-class surface**, not a modal.
5. **A speaking avatar driven by the real agent answer** — Muse's avatar is a persona; ours is
   wired to fleet output.
6. **Evidence trail with run ids and tool names**, streamed live from the Gateway audit log.
7. **Maroon + champagne premium identity** — instantly distinguishable from Muse's blue/white.
8. **Token-gated LAN access** — the app never talks to an open port.
9. **Amber "approval required" state on the avatar ring** — the agent can *ask* for permission
   visually.
10. **Zero-mock policy** — if the Gateway is down the UI says `offline: <error>`, never fake data.
