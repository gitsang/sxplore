# smbj
-keep class com.hierynomus.** { *; }
-dontwarn com.hierynomus.**
# bouncycastle
-dontwarn org.bouncycastle.**
# nanohttpd
-keep class fi.iki.elonen.** { *; }
# slf4j
-dontwarn org.slf4j.**
# Please add these rules to your existing keep rules in order to suppress warnings.
# This is generated automatically by the Android Gradle plugin.
-dontwarn javax.el.BeanELResolver
-dontwarn javax.el.ELContext
-dontwarn javax.el.ELResolver
-dontwarn javax.el.ExpressionFactory
-dontwarn javax.el.FunctionMapper
-dontwarn javax.el.ValueExpression
-dontwarn javax.el.VariableMapper
# mbassy event bus (smbj dependency): instantiates handler invokers via
# reflection; R8 must keep its constructors (release SMB connect failed).
-keep class net.engio.mbassy.** { *; }
-dontwarn net.engio.mbassy.**
