# RoninLink: keep our own code exactly as written (enum valueOf from saved settings, JSON field names, services,
# receivers). R8 still optimises and shrinks the libraries, which is where Compose's speed comes from.
-keep class dev.roninlink.** { *; }
-keepattributes SourceFile,LineNumberTable
