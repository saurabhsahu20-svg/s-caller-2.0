# Emerald glass launcher icon

The owner supplied a green phone-and-radio-waves reference and requested a professional futuristic app icon. The final color artwork was created with the built-in Imagegen tool, using that reference. The existing app name remains S Caller Premium.

## Integrated assets

- Color master: `app/src/main/res/drawable-nodpi/s_caller_icon_foreground.png`, 1254 × 1254 pixels. The generated PNG is copied without pixel edits.
- Bitmap wrapper: `drawable/ic_launcher_foreground.xml`.
- Normal and round adaptive icons: the existing API-26 resources, plus API-33 variants with a dedicated monochrome layer.
- Monochrome: `drawable/ic_launcher_monochrome.xml`, a native vector adaptation of the handset and three signal arcs for supported themed launchers.
- Background color: `#010402`.

The square artwork has a full-bleed dark background and no baked outer icon frame. Android supplies the launcher mask. Its essential bright artwork fits within a measured radius of 30.77 dp when mapped to a 108 dp adaptive layer; Android's guaranteed safe circle has a radius of 33 dp. The brightness measurement is a packing check, not a substitute for reviewing the actual rendered icon. The monochrome layer uses a transparent vector rather than the opaque PNG.

The notification status icon remains an independent small white phone symbol. App notification icons have a different presentation contract from launcher art.

## Final generation prompt

> Use case: style-transfer / logo-brand. Asset type: one final square Android launcher icon artwork for S Caller Premium, not a mockup or presentation. Use the attached low-resolution green phone icon as the design reference and redesign it into a polished futuristic premium icon. Preserve its unmistakable diagonal curved telephone handset and three clean wireless signal arcs at upper right, emerald/lime green identity, sculpted glass depth, and a very restrained warm golden glint near the lower right. Replace the blurry reddish outer background with a seamless very dark obsidian-emerald background extending to all four square edges. Make the handset bold, beautiful and instantly readable at tiny launcher size: precise beveled emerald glass, mint-white reflective highlights, deep controlled shadows, elegant restrained green glow, clean intentional geometry. Slightly dimensional front-facing presentation, not a tilted app tile. The handset plus three signal arcs should form one cohesive centered emblem, with ALL essential bright parts contained within the central 58 percent of the square canvas; leave generous dark negative space around it for Android adaptive masking. Background can have extremely subtle green illumination but no detailed scenery. Professional high-end industrial design, crisp contours, calm contrast, no messy electric effects. A single finished 1:1 square image, ideally 1024x1024 or higher. Do not draw a separate rounded-square frame or border: Android will supply the icon mask. No text, no letters, no label, no watermark, no phone device mockup, no contact screenshot, no collage, no surrounding UI, no checkerboard, no WhatsApp chat-bubble outline.

## Android references

- [Adaptive icon design and safe zones](https://developer.android.com/develop/ui/compose/system/icon_design_adaptive)
- [AdaptiveIconDrawable](https://developer.android.com/reference/android/graphics/drawable/AdaptiveIconDrawable)

Version-specific build and rendering results are recorded in [BUILD_STATUS.md](BUILD_STATUS.md).
