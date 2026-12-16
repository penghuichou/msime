# Keep JNI native bridge methods intact under R8
-keep class io.github.penghuichou.msime.lite.engine.NativeEngine {
    native <methods>;
}
-keep class io.github.penghuichou.msime.lite.ime.MsimeLiteService { *; }
