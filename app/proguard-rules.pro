# Add project specific ProGuard rules here.
# By default, the flags in this file are appended to flags specified
# in C:\Users\Sanjay\AppData\Local\Android\Sdk/tools/proguard/proguard-android.txt
# You can edit the include path and order by changing the proguardFiles
# directive in build.gradle.

# For more details, see
# http://developer.android.com/guide/developing/tools/proguard.html

# Add any project specific keep rules here:

# If you use certain libraries that require specific rules, add them here.

# Firebase Realtime Database maps this class by reflection (getValue(UserProfile::class.java)).
-keep class com.tictactoe.icc.UserProfile { *; }
-keepclassmembers class com.tictactoe.icc.UserProfile { <init>(); }
-keepattributes Signature,*Annotation*

# Credential Manager + Google Identity
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }
-keep class com.tictactoe.icc.model.** { *; }
