# Gson DTOs: field names are the wire format; keep them if minification is enabled.
-keep class cn.edu.sicnu.scnujw.feature.shower.model.** { *; }
-keepattributes Signature
-keepattributes *Annotation*
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
