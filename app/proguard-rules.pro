# snakeyaml-engine uses no reflection for the APIs we call; keep it simple.
-dontwarn java.beans.**
-keep class org.snakeyaml.engine.** { *; }
