# VESPER Release APK R8/ProGuard hardening rules

# Preserve line numbers and source file info for crash diagnostics
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations

# Keep all serialized config, session, voice, and phone-control data models
-keep class com.vesper.assistant.core.config.SavedProviderProfile { *; }
-keep class com.vesper.assistant.core.config.SavedProviderProfile$* { *; }
-keep class com.vesper.assistant.core.config.CustomHeader { *; }
-keep class com.vesper.assistant.core.config.CustomApiProtocol { *; }
-keep class com.vesper.assistant.core.config.ApiMode { *; }
-keep class com.vesper.assistant.core.config.AppConfig { *; }
-keep class com.vesper.assistant.core.config.VoiceProvider { *; }
-keep class com.vesper.assistant.core.config.CustomApiConfig { *; }
-keep class com.vesper.assistant.core.sessions.SessionRecord { *; }
-keep class com.vesper.assistant.core.sessions.SessionMessage { *; }
-keep class com.vesper.assistant.core.chat_engine.ChatMessage { *; }
-keep class com.vesper.assistant.core.chat_engine.ChatAttachment { *; }
-keep class com.vesper.assistant.core.chat_engine.ChatRole { *; }
-keep class com.vesper.assistant.core.voices.VoiceProfile { *; }
-keep class com.vesper.assistant.core.personas.PersonaProfile { *; }

# Keep Phone Control Engine planner DTOs, models, and tool contracts
-keep class com.vesper.assistant.core.phone_control.PlannedStepAction { *; }
-keep class com.vesper.assistant.core.phone_control.PlannedStepAction$* { *; }
-keep class com.vesper.assistant.core.phone_control.PhoneControlOutcome { *; }
-keep class com.vesper.assistant.core.phone_control.ConnectivityTarget { *; }
-keep class com.vesper.assistant.core.phone_control.ConnectivityCommand { *; }
-keep class com.vesper.assistant.core.phone_control.AutomationState { *; }
-keep class com.vesper.assistant.core.phone_control.PendingTaskState { *; }
-keep class com.vesper.assistant.core.phone_control.PendingTaskType { *; }
-keep class com.vesper.assistant.core.phone_control.ContactCandidate { *; }
-keep class com.vesper.assistant.core.phone_control.DiagnosticTraceEntry { *; }
-keep class com.vesper.assistant.core.phone_control.DiagnosticsSnapshot { *; }
-keep class com.vesper.assistant.core.phone_control.ToolCallRequest { *; }
-keep class com.vesper.assistant.core.phone_control.ToolCallResult { *; }
-keep class com.vesper.assistant.core.phone_control.HandoverRequest { *; }
-keep class com.vesper.assistant.core.phone_control.MediaAction { *; }
-keep class com.vesper.assistant.core.phone_control.NotificationSnapshot { *; }
-keep class com.vesper.assistant.core.phone_control.IntentClassification { *; }
-keep class com.vesper.assistant.core.phone_control.VesperAccessibilityService { *; }
-keep class com.vesper.assistant.core.phone_control.VesperNotificationService { *; }
-keep class com.vesper.assistant.core.phone_control.VesperControlOverlayService { *; }
-keep class com.vesper.assistant.core.voice_engine.VesperVoiceForegroundService { *; }

# Keep enums cleanly for valueOf/values lookups
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# OkHttp / Okio / org.json safety
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keep class org.json.** { *; }
