/*
 * Forces the return value of functions of an app's native libraries.
 *
 * The Xposed framework calls native_init() when this library is loaded and hands over its hook
 * function. From then on it tells us about every library the app loads; when one of them holds a
 * function a unit names, that function is replaced by a stub that only returns the unit's value.
 */
#include <android/log.h>
#include <dlfcn.h>
#include <jni.h>
#include <pthread.h>
#include <stdint.h>
#include <string.h>

#define TAG "FlexDroid"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)

typedef int (*HookFunType)(void *func, void *replace, void **backup);
typedef int (*UnhookFunType)(void *func);
typedef void (*NativeOnModuleLoaded)(const char *name, void *handle);
typedef struct {
    uint32_t version;
    HookFunType hook_func;
    UnhookFunType unhook_func;
} NativeAPIEntries;

#define SLOTS 32
#define SEEN 256

static struct {
    int used;
    char lib[128];
    char sym[256];
    long value;
    void *target; /* the hooked function, or NULL while its library is not loaded */
    void *backup;
} slots[SLOTS];

/* The libraries loaded since we came in, to hook a unit added while the app runs. */
static struct {
    char name[256];
    void *handle;
} seen[SEEN];
static int seen_count;

static HookFunType hook_func;
static UnhookFunType unhook_func;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;

/* One stub per slot: whatever the arguments, it returns the slot's value. */
#define EACH(X) \
    X(0) X(1) X(2) X(3) X(4) X(5) X(6) X(7) X(8) X(9) X(10) X(11) X(12) X(13) X(14) X(15) \
    X(16) X(17) X(18) X(19) X(20) X(21) X(22) X(23) X(24) X(25) X(26) X(27) X(28) X(29) X(30) X(31)
#define STUB(i) static long stub##i(void) { return slots[i].value; }
EACH(STUB)
#define ENTRY(i) (void *) stub##i,
static void *const stubs[SLOTS] = {EACH(ENTRY)};

/* Whether the loaded library's path is the library named: the same file name. */
static int is_library(const char *path, const char *lib) {
    size_t path_len = strlen(path), lib_len = strlen(lib);
    if (lib_len == 0 || path_len < lib_len) return 0;
    if (strcmp(path + path_len - lib_len, lib) != 0) return 0;
    return path_len == lib_len || path[path_len - lib_len - 1] == '/';
}

static void try_hook(int i, void *handle) {
    if (slots[i].target != NULL || hook_func == NULL) return;
    void *target = dlsym(handle, slots[i].sym);
    if (target == NULL) {
        LOGW("native: %s has no function %s", slots[i].lib, slots[i].sym);
        return;
    }
    if (hook_func(target, stubs[i], &slots[i].backup) == 0) {
        slots[i].target = target;
        LOGI("native: %s in %s now returns %ld", slots[i].sym, slots[i].lib, slots[i].value);
    } else {
        LOGW("native: could not hook %s in %s", slots[i].sym, slots[i].lib);
    }
}

static void on_library_loaded(const char *name, void *handle) {
    if (name == NULL || handle == NULL) return;
    pthread_mutex_lock(&lock);
    int known = 0;
    for (int i = 0; i < seen_count; i++) {
        if (strcmp(seen[i].name, name) == 0) {
            seen[i].handle = handle;
            known = 1;
            break;
        }
    }
    if (!known && seen_count < SEEN && strlen(name) < sizeof(seen[0].name)) {
        strcpy(seen[seen_count].name, name);
        seen[seen_count].handle = handle;
        seen_count++;
    }
    for (int i = 0; i < SLOTS; i++) {
        if (slots[i].used && slots[i].target == NULL && is_library(name, slots[i].lib)) try_hook(i, handle);
    }
    pthread_mutex_unlock(&lock);
}

__attribute__((visibility("default"), used))
NativeOnModuleLoaded native_init(const NativeAPIEntries *entries) {
    hook_func = entries->hook_func;
    unhook_func = entries->unhook_func;
    LOGI("native: ready");
    return on_library_loaded;
}

/* 1 when the framework handed over its hook function. */
__attribute__((visibility("default")))
JNIEXPORT jboolean JNICALL Java_app_flexdroid_hook_NativeBridge_ready(JNIEnv *env, jclass clazz) {
    return hook_func != NULL;
}

/* Takes every hook out again. */
__attribute__((visibility("default")))
JNIEXPORT void JNICALL Java_app_flexdroid_hook_NativeBridge_clear(JNIEnv *env, jclass clazz) {
    pthread_mutex_lock(&lock);
    for (int i = 0; i < SLOTS; i++) {
        if (slots[i].used && slots[i].target != NULL && unhook_func != NULL) unhook_func(slots[i].target);
        memset(&slots[i], 0, sizeof(slots[i]));
    }
    pthread_mutex_unlock(&lock);
}

/*
 * Makes the function return the value. Answers 2 when it is hooked now, 1 when it waits for its
 * library to be loaded, 0 when there is no room left and -1 when a name is too long.
 */
__attribute__((visibility("default")))
JNIEXPORT jint JNICALL Java_app_flexdroid_hook_NativeBridge_set(
        JNIEnv *env, jclass clazz, jstring lib, jstring sym, jlong value) {
    const char *lib_chars = (*env)->GetStringUTFChars(env, lib, NULL);
    const char *sym_chars = (*env)->GetStringUTFChars(env, sym, NULL);
    jint answer = -1;
    if (lib_chars != NULL && sym_chars != NULL &&
        strlen(lib_chars) < sizeof(slots[0].lib) && strlen(sym_chars) < sizeof(slots[0].sym)) {
        answer = 0;
        pthread_mutex_lock(&lock);
        for (int i = 0; i < SLOTS; i++) {
            if (slots[i].used) continue;
            slots[i].used = 1;
            strcpy(slots[i].lib, lib_chars);
            strcpy(slots[i].sym, sym_chars);
            slots[i].value = (long) value;
            for (int k = 0; k < seen_count && slots[i].target == NULL; k++) {
                if (is_library(seen[k].name, slots[i].lib)) try_hook(i, seen[k].handle);
            }
            answer = slots[i].target != NULL ? 2 : 1;
            break;
        }
        pthread_mutex_unlock(&lock);
    }
    if (lib_chars != NULL) (*env)->ReleaseStringUTFChars(env, lib, lib_chars);
    if (sym_chars != NULL) (*env)->ReleaseStringUTFChars(env, sym, sym_chars);
    return answer;
}
