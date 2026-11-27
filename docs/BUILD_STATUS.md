# S Caller Premium 2.3.0 preview — validation in progress

The multiple-call, history, keypad and icon changes are implemented. The local application APK, instrumentation APK and all **66 JVM tests** compiled/passed with zero test failures, errors or skips. Python parser checks report **8 passes**.

CI build/lint, Android 17 runtime calls, Android 8 feature compatibility, signed APK identity and visual review remain pending for this source revision. No emulator or physical-phone success is claimed merely from adding the workflow.

The conference suite requires a real platform conference parent and participants, not just two calls becoming active. Emulator modem limitations may prevent this; any unexercised or unsuccessful merge will be reported separately from passing waiting/hold/swap checks.

See [FEATURES_2.3.md](FEATURES_2.3.md), [ICON_DESIGN.md](ICON_DESIGN.md) and [DEVICE_TEST_PLAN.md](DEVICE_TEST_PLAN.md). The previous verified build is archived in [BUILD_2.2.0.md](BUILD_2.2.0.md).
