// The UserService serializes calls. No path, ioctl or key code is supplied by clients.
#include <jni.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/uinput.h>
#include <stdint.h>
#include <string.h>
#include <sys/ioctl.h>
#include <time.h>
#include <unistd.h>

#define JNI(name) Java_io_github_ns2pro_android_PadService_##name
#define EFFECTS 16
static int fd = -1, feedback;
static const unsigned short buttons[] = {
    BTN_START, BTN_SELECT, BTN_THUMBL, BTN_THUMBR, BTN_TL, BTN_TR, BTN_TL2, BTN_TR2,
    BTN_SOUTH, BTN_EAST, BTN_NORTH, BTN_WEST
};
static const unsigned short axes[] = { ABS_X, ABS_Y, ABS_Z, ABS_RZ, ABS_HAT0X, ABS_HAT0Y, ABS_BRAKE, ABS_GAS };
static struct slot {
    struct ff_effect effect;
    int64_t start, end;
} slots[EFFECTS];

static int64_t ms(void) {
    struct timespec t;
    clock_gettime(CLOCK_BOOTTIME, &t);
    return (int64_t)t.tv_sec * 1000 + t.tv_nsec / 1000000;
}

static int setup(int ff) {
    fd = open("/dev/uinput", O_RDWR | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0) return -errno;
    int version = 0;
    if (ioctl(fd, UI_GET_VERSION, &version) < 0 || version < 5) return -EOPNOTSUPP;
    if (ioctl(fd, UI_SET_EVBIT, EV_KEY) || ioctl(fd, UI_SET_EVBIT, EV_ABS)) return -errno;
    for (size_t i = 0; i < 12; ++i)
        if (ioctl(fd, UI_SET_KEYBIT, buttons[i])) return -errno;
    for (size_t i = 0; i < 8; ++i) {
        struct uinput_abs_setup a = { .code = axes[i] };
        a.absinfo.minimum = i < 4 ? -32767 : i < 6 ? -1 : 0;
        a.absinfo.maximum = i < 4 ? 32767 : i < 6 ? 1 : 255;
        if (ioctl(fd, UI_SET_ABSBIT, axes[i]) || ioctl(fd, UI_ABS_SETUP, &a)) return -errno;
    }
    if (ff && (ioctl(fd, UI_SET_EVBIT, EV_FF) || ioctl(fd, UI_SET_FFBIT, FF_RUMBLE))) return -EOPNOTSUPP;
    struct uinput_setup config = {
        .id = { BUS_VIRTUAL, 0x1209, 0x4e32, 1 },
        .name = "NS2ProCon Virtual Pad",
        .ff_effects_max = ff ? EFFECTS : 0
    };
    if (ioctl(fd, UI_DEV_SETUP, &config) || ioctl(fd, UI_DEV_CREATE)) return -errno;
    feedback = ff;
    return ff;
}

JNIEXPORT jint JNICALL JNI(create)(JNIEnv *env, jobject self) {
    if (fd >= 0) return -EBUSY;
    memset(slots, 0, sizeof(slots));
    int result = setup(1);
    if (result < 0 && fd >= 0) {
        close(fd);
        result = setup(0);
    }
    if (result < 0 && fd >= 0) { close(fd); fd = -1; }
    return result;
}

static int send_state(const jint *v) {
    struct input_event report[21] = {0};
    const int k = v[0];
    const int values[] = {v[1],v[2],v[3],v[4], !!(k&8)-!!(k&4), !!(k&2)-!!(k&1),
                          (k&1024) ? 255 : 0, (k&2048) ? 255 : 0};
    for (int i = 0; i < 12; ++i) {
        report[i].type = EV_KEY;
        report[i].code = buttons[i];
        report[i].value = (k >> (4 + i)) & 1;
    }
    for (int i = 0; i < 8; ++i) {
        report[i+12].type = EV_ABS;
        report[i+12].code = axes[i];
        report[i+12].value = values[i];
    }
    report[20].type = EV_SYN;
    report[20].code = SYN_REPORT;
    return write(fd,report,sizeof(report)) == sizeof(report) ? 0 : -EIO;
}

static int pump(int64_t now) {
    struct input_event e;
    for (int i = 0; i < 64; ++i) {
        ssize_t n = read(fd,&e,sizeof(e));
        if (n < 0 && (errno == EINTR || errno == EAGAIN)) break;
        if (n != sizeof(e)) return -EIO;
        if (e.type == EV_UINPUT && e.code == UI_FF_UPLOAD) {
            struct uinput_ff_upload up = { .request_id = (unsigned)e.value };
            if (ioctl(fd, UI_BEGIN_FF_UPLOAD, &up)) return -errno;
            int id = up.effect.id;
            if (id < 0 || id >= EFFECTS || up.effect.type != FF_RUMBLE) up.retval = -EINVAL;
            else { slots[id].effect = up.effect; up.retval = 0; }
            if (ioctl(fd, UI_END_FF_UPLOAD, &up)) return -errno;
        } else if (e.type == EV_UINPUT && e.code == UI_FF_ERASE) {
            struct uinput_ff_erase er = { .request_id = (unsigned)e.value };
            if (ioctl(fd, UI_BEGIN_FF_ERASE, &er)) return -errno;
            er.retval = er.effect_id < EFFECTS ? 0 : -EINVAL;
            if (!er.retval) memset(&slots[er.effect_id],0,sizeof(struct slot));
            if (ioctl(fd, UI_END_FF_ERASE, &er)) return -errno;
        } else if (e.type == EV_FF && e.code < EFFECTS) {
            struct slot *s = &slots[e.code];
            s->start = now + s->effect.replay.delay;
            int64_t length = (int64_t)s->effect.replay.length * e.value;
            s->end = e.value <= 0 ? 0 : s->start + (length > 0 && length < 5000 ? length : 5000);
        }
    }
    return 0;
}

JNIEXPORT jlong JNICALL JNI(update)(JNIEnv *env, jobject self, jintArray frame, jboolean clear) {
    if (fd < 0 || !frame || (*env)->GetArrayLength(env,frame) != 5) return -EINVAL;
    jint v[5];
    (*env)->GetIntArrayRegion(env,frame,0,5,v);
    if (send_state(v)) return -EIO;
    if (!feedback) return 0;
    int64_t now = ms();
    if (pump(now)) return -EIO;
    unsigned strong = 0, weak = 0;
    for (int i = 0; i < EFFECTS; ++i) {
        struct slot *s = &slots[i];
        if (clear) s->end = 0;
        if (now < s->start || now >= s->end) continue;
        struct ff_rumble_effect r = s->effect.u.rumble;
        if (r.strong_magnitude > strong) strong = r.strong_magnitude;
        if (r.weak_magnitude > weak) weak = r.weak_magnitude;
    }
    return ((jlong)strong << 16) | weak;
}

JNIEXPORT void JNICALL JNI(release)(JNIEnv *env, jobject self) {
    if (fd < 0) return;
    const jint neutral[5] = {0};
    send_state(neutral);
    ioctl(fd,UI_DEV_DESTROY);
    close(fd);
    fd = -1;
}
