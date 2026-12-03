# Protobuf lite stores generated field names in RawMessageInfo and resolves them
# reflectively at runtime. Keep those field names while still allowing R8 to
# optimize and obfuscate the generated message classes themselves.
-keepclassmembers,allowoptimization class com.gaiaframework.gaia.core.data.proto.** {
    <fields>;
}
