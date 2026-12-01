# Protobuf
-shrinkunusedprotofields

# Commons-compress
-dontwarn com.github.luben.zstd.**

# Shizuku binder handshake: the server marshals these by class name.
-keep class moe.shizuku.api.BinderContainer { *; }
-keep class rikka.shizuku.BinderContainer { *; }
