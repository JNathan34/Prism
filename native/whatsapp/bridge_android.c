// JNI passes UTF-8 bytes so non-BMP characters survive exactly as dictated.
#include <jni.h>
#include <stdlib.h>
#include <string.h>
extern char *PrismCommand(char *, int);

JNIEXPORT jbyteArray JNICALL
Java_com_macedonga_visor_prism_WhatsAppNative_command(JNIEnv *env, jobject self, jbyteArray request) {
    jsize len = (*env)->GetArrayLength(env, request);
    if (len <= 0 || len > 16384) return NULL;
    char *bytes = malloc(len);
    if (!bytes) return NULL;
    (*env)->GetByteArrayRegion(env, request, 0, len, (jbyte*)bytes);
    char *response = PrismCommand(bytes, len);
    free(bytes);
    if (!response) return NULL;
    jsize size = (jsize)strlen(response);
    jbyteArray out = (*env)->NewByteArray(env, size);
    if (out) (*env)->SetByteArrayRegion(env, out, 0, size, (jbyte*)response);
    free(response);
    return out;
}
