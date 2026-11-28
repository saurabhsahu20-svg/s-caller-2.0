# Owner-selected framed icon — 2.3.1

The owner selected a new 1254 × 1254 green/gold framed phone image. This update uses that exact JPEG, including the frame, highlights and background. It is not a regenerated variation.

## Integrated assets

- Color asset: `app/src/main/res/drawable-nodpi/s_caller_icon_foreground.jpg`.
- Source and packaged resource SHA-256: `df423e57ca45dbe9cae3e1c7921405634e1bc2350f6dd2553c6d87ad7726d0b1`.
- Source size: 106,486 bytes; RGB JPEG; 1254 × 1254 pixels.
- Launcher foreground: `drawable/ic_launcher_foreground.xml`, with 19% inset on each side around the bitmap. The image file is copied byte for byte; scaling is performed by Android drawable layout.
- Header: the full image is fitted into its square container; the previous 1.3× zoom is removed.
- Normal and round adaptive launcher resources resolve the same image. Supported themed launchers use the existing monochrome handset-and-waves vector, which follows the launcher's chosen color.

## Adaptive-mask fit

The inset leaves 62% of the foreground width for the image. Read-only pixel measurement maps the bright artwork (any RGB channel at least 96) to a maximum radius of 32.854 dp within a 108 dp adaptive foreground. That fits the 33 dp guaranteed safe circle. Low glow at threshold 64 reaches 34.283 dp, so this is a bright-art packing check rather than a guarantee that every background/glow pixel survives every launcher mask or animation. The installed icon still requires visual review.

Fractional `InsetDrawable` support begins at API 26, matching the app's Android 8 minimum. Actual build and installed-resource results are recorded in [BUILD_STATUS.md](BUILD_STATUS.md).

## References and previous artwork

- [Android adaptive icon design](https://developer.android.com/develop/ui/compose/system/icon_design_adaptive)
- [InsetDrawable fractional insets](https://developer.android.com/reference/android/graphics/drawable/InsetDrawable)
- [Previous 2.3.0 artwork and generation prompt](ICON_DESIGN_2.3.0.md)
