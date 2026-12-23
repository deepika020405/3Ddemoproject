# Room databases (including WorkManager's WorkDatabase_Impl) are instantiated via reflection.
# room-runtime 2.6.1 omits constructors from its consumer rules, causing R8 full mode to strip
# WorkDatabase_Impl.<init>() and crash on app launch.
-keep class * extends androidx.room.RoomDatabase {
    public <init>();
}
-keep class androidx.work.impl.WorkDatabase_Impl {
    public <init>();
    public *;
}
