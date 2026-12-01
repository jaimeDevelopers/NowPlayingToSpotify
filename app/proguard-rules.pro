# R8 rules for Now Playing to Spotify.
# Retrofit, OkHttp, kotlinx.serialization, Room, DataStore and the Spotify auth library ship
# their own consumer rules; only app-specific reflection is covered here.

# Retrofit reads the generic return types (e.g. Paging<SpotifyPlaylist>) and annotations of the
# service interfaces at runtime. R8 full mode strips them unless kept.
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, AnnotationDefault
-keep,allowobfuscation interface com.jaime.addtracksspotifynowplaying.data.spotify.SpotifyWebApi { *; }
-keep,allowobfuscation interface com.jaime.addtracksspotifynowplaying.data.spotify.SpotifyAccountsApi { *; }

# kotlinx.serialization looks up generated serializers of the response models (including the
# generic Paging<T>) through their companion objects.
-keepclassmembers @kotlinx.serialization.Serializable class com.jaime.addtracksspotifynowplaying.** {
    static ** Companion;
    *** serializer(...);
}

# Keep readable stack traces for crash reports from users.
-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile
