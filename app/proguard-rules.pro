# Preserve generic signatures and runtime annotations used by Retrofit and provider SDK adapters.
# Library-specific consumer rules remain authoritative; avoid broad class keeps here.
-keepattributes Signature,InnerClasses,EnclosingMethod
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault

# GeneratedMessageLite stores generated field names in its runtime message metadata.
# Keep the names of our Proto DataStore fields so release shrinking cannot break
# session-envelope parsing during application startup.
-keep class com.johnsontech.kanbantasker.core.auth.proto.** {
    *;
}

# Nimbus JOSE exposes optional EdDSA/X25519/XChaCha integrations through Tink.
# MSAL/Kanban authentication does not select these algorithms, and Tink is not a runtime dependency.
-dontwarn com.google.crypto.tink.subtle.Ed25519Sign$KeyPair
-dontwarn com.google.crypto.tink.subtle.Ed25519Sign
-dontwarn com.google.crypto.tink.subtle.Ed25519Verify
-dontwarn com.google.crypto.tink.subtle.X25519
-dontwarn com.google.crypto.tink.subtle.XChaCha20Poly1305
