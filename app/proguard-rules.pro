# Keep the public extension entry point and all extension-owned code and names.
# This is dependency-size reduction, not obfuscation.
-dontobfuscate
-dontoptimize
-keepattributes SourceFile,LineNumberTable,Signature,*Annotation*,InnerClasses,EnclosingMethod
-keep class com.limingdawn.xed.clsp.** { *; }
