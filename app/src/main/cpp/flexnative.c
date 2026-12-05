/*
 * Changes the return value and the arguments of functions of native libraries.
 *
 * The Xposed framework calls native_init() when this library is loaded and hands over its hook
 * function. From then on it tells us about every library the app loads; when one of them holds a
 * function a unit names, that function is replaced by a stub that does what the unit says.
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

#define SLOTS 64
#define ARGS 8
#define SEEN 256

static struct {
    int used;
    char lib[128];
    char sym[256];
    long value;
    int has_value;         /* 0: the function still runs and its own result is returned */
    unsigned arg_mask;     /* bit n set: argument n is replaced by args[n] */
    long args[ARGS];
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

/*
 * One stub per slot. It replaces the arguments the unit names, then either returns the unit's
 * value without running the function or runs the function and returns what it gives. Only
 * whole-number and pointer arguments are reached this way (the first eight), not floats.
 */
#define EACH(X) \
    X(0) X(1) X(2) X(3) X(4) X(5) X(6) X(7) X(8) X(9) X(10) X(11) X(12) X(13) X(14) X(15) \
    X(16) X(17) X(18) X(19) X(20) X(21) X(22) X(23) X(24) X(25) X(26) X(27) X(28) X(29) X(30) X(31) \
    X(32) X(33) X(34) X(35) X(36) X(37) X(38) X(39) X(40) X(41) X(42) X(43) X(44) X(45) X(46) X(47) \
    X(48) X(49) X(50) X(51) X(52) X(53) X(54) X(55) X(56) X(57) X(58) X(59) X(60) X(61) X(62) X(63)
typedef long (*AnyFun)(long, long, long, long, long, long, long, long);
static long run(int i, long a[ARGS]) {
    unsigned mask = slots[i].arg_mask;
    if (slots[i].has_value && mask == 0) return slots[i].value;
    for (int n = 0; n < ARGS; n++) if (mask & (1u << n)) a[n] = slots[i].args[n];
    AnyFun original = (AnyFun) slots[i].backup;
    if (slots[i].has_value || original == NULL) return slots[i].value;
    return original(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7]);
}
#define STUB(i) \
    static long stub##i(long a0, long a1, long a2, long a3, long a4, long a5, long a6, long a7) { \
        long a[ARGS] = {a0, a1, a2, a3, a4, a5, a6, a7}; \
        return run(i, a); \
    }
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
        LOGI("native: %s in %s hooked (returns %s, arguments changed: 0x%x)", slots[i].sym, slots[i].lib,
             slots[i].has_value ? "a fixed value" : "its own result", slots[i].arg_mask);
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
 * Sets what a function is to do: return a value, take other arguments, or both. Answers 2 when it is hooked now, 1 when it waits for its
 * library to be loaded, 0 when there is no room left and -1 when a name is too long.
 */
__attribute__((visibility("default")))
JNIEXPORT jint JNICALL Java_app_flexdroid_hook_NativeBridge_set(
        JNIEnv *env, jclass clazz, jstring lib, jstring sym, jboolean has_value, jlong value,
        jint arg_mask, jlongArray args) {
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
            slots[i].has_value = has_value ? 1 : 0;
            slots[i].arg_mask = (unsigned) arg_mask & 0xFFu;
            if (args != NULL) {
                jlong given[ARGS] = {0};
                jsize count = (*env)->GetArrayLength(env, args);
                (*env)->GetLongArrayRegion(env, args, 0, count < ARGS ? count : ARGS, given);
                for (int n = 0; n < ARGS; n++) slots[i].args[n] = (long) given[n];
            }
            for (int k = 0; k < seen_count && slots[i].target == NULL; k++) {
                if (is_library(seen[k].name, slots[i].lib)) try_hook(i, seen[k].handle);
            }
            if (slots[i].target == NULL) {
                /* A system library is in memory before we are: ask for it by name. */
                void *already = dlopen(slots[i].lib, RTLD_NOW | RTLD_NOLOAD);
                if (already != NULL) try_hook(i, already);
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
