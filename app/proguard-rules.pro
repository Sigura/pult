# protobuf-javalite reads message fields by name through reflection and ships no rules of its own.
-keep class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }
