# PlainChat ultra-slim native Activity R8/ProGuard configuration.
# Zero reflection is used by the refactored app; keep rules below safeguard Android framework callbacks only.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
