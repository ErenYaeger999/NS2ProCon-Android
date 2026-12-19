//! Typed JNI adapter. Kotlin retains GATT and transport lifetimes. Each BLE session
//! owns one opaque, revocable ID and one reusable result array. No pointers cross JNI.
#![forbid(unsafe_op_in_unsafe_fn)]
#![allow(non_snake_case)]
use jni::objects::{JByteArray, JDoubleArray, JObject};
use jni::sys::{jboolean, jbyteArray, jdouble, jint, jlong};
use jni::JNIEnv;
use ns2pro_core::{
    haptics,
    input::{self, Calibration, Config, Input, Report, Stick},
    joy::{self, Mode},
    motion::{Tracker, Vector},
    protocol::{self, Advertisement, Command},
    stream::{self, Sequence},
};
use std::{
    collections::HashMap,
    ptr,
    sync::{
        atomic::{AtomicI64, Ordering},
        LazyLock, Mutex,
    },
};

const HZ: i64 = 1000; // SystemClock.elapsedRealtime()
struct Session {
    mode: Mode,
    config: Config,
    halves: joy::Set,
    seq: Sequence,
    tracker: Tracker,
}
static SESSIONS: LazyLock<Mutex<HashMap<i64, Session>>> = LazyLock::new(Default::default);
static NEXT: AtomicI64 = AtomicI64::new(1);
fn with<T: Default>(id: i64, f: impl FnOnce(&mut Session) -> T) -> T {
    SESSIONS
        .lock()
        .ok()
        .and_then(|mut sessions| sessions.get_mut(&id).map(f))
        .unwrap_or_default()
}
fn bytes(env: &JNIEnv, data: &JByteArray) -> Option<Vec<u8>> {
    if data.is_null() || !(1..=512).contains(&env.get_array_length(data).ok()?) {
        return None;
    }
    env.convert_byte_array(data).ok()
}
fn array(env: &JNIEnv, data: &[u8]) -> jbyteArray {
    env.byte_array_from_slice(data)
        .map(|a| a.into_raw())
        .unwrap_or(ptr::null_mut())
}
fn cal(d: &[f64]) -> Calibration {
    Calibration {
        center: Stick { x: d[0], y: d[1] },
        maximum: Stick { x: d[2], y: d[3] },
        minimum: Stick { x: d[4], y: d[5] },
    }
}

#[no_mangle]
pub extern "system" fn Java_io_github_ns2pro_protocol_Native_identify(
    env: JNIEnv,
    _: JObject,
    data: JByteArray,
) -> jint {
    match bytes(&env, &data).and_then(|d| protocol::identify(&d)) {
        Some((pid, Advertisement::Discovery, _)) => i32::from(pid),
        _ => 0,
    }
}
#[no_mangle]
pub extern "system" fn Java_io_github_ns2pro_protocol_Native_command(
    env: JNIEnv,
    _: JObject,
    kind: jint,
    arg: jint,
) -> jbyteArray {
    let command = match (kind, arg) {
        (0, 0..=3) => Command::Read(protocol::CALIBRATION_SLOTS[arg as usize]),
        (1, 2 | 4 | 5) => Command::Feature(arg as u8),
        (2, 5 | 9) => Command::Select(arg as u8),
        (3, 0) => Command::Start,
        (4, 7 | 8) => Command::RestoreJoy(arg as u8),
        _ => return ptr::null_mut(),
    };
    let mut buf = [0; 16];
    command
        .encode(&mut buf)
        .map_or(ptr::null_mut(), |n| array(&env, &buf[..n]))
}
#[no_mangle]
pub extern "system" fn Java_io_github_ns2pro_protocol_Native_calibration(
    env: JNIEnv,
    _: JObject,
    slot: jint,
    data: JByteArray,
    out: JDoubleArray,
) -> jboolean {
    let Some(addr) = protocol::CALIBRATION_SLOTS.get(slot as usize) else {
        return 0;
    };
    let Some(c) = bytes(&env, &data)
        .and_then(|d| Calibration::parse(protocol::calibration_response(&d, *addr)?))
    else {
        return 0;
    };
    env.set_double_array_region(
        out,
        0,
        &[
            c.center.x,
            c.center.y,
            c.maximum.x,
            c.maximum.y,
            c.minimum.x,
            c.minimum.y,
        ],
    )
    .is_ok()
    .into()
}
#[no_mangle]
pub extern "system" fn Java_io_github_ns2pro_protocol_Native_create(
    _: JNIEnv,
    _: JObject,
    pair: jboolean,
    x: jdouble,
    y: jdouble,
    z: jdouble,
) -> jlong {
    let mut tracker = Tracker::default();
    let bias = Vector { x, y, z };
    if bias.valid_bias() {
        tracker.bias = bias;
    }
    let id = NEXT.fetch_add(1, Ordering::Relaxed);
    let Ok(mut sessions) = SESSIONS.lock() else {
        return 0;
    };
    sessions.insert(
        id,
        Session {
            mode: if pair != 0 { Mode::Pair } else { Mode::Pro },
            tracker,
            halves: Default::default(),
            seq: Default::default(),
            config: Default::default(),
        },
    );
    id
}
#[no_mangle]
pub extern "system" fn Java_io_github_ns2pro_protocol_Native_destroy(
    _: JNIEnv,
    _: JObject,
    id: jlong,
) {
    if let Ok(mut sessions) = SESSIONS.lock() {
        sessions.remove(&id);
    }
}
#[no_mangle]
pub extern "system" fn Java_io_github_ns2pro_protocol_Native_configure(
    env: JNIEnv,
    _: JObject,
    id: jlong,
    axes: JDoubleArray,
    zone: jint,
    layout: jint,
    gl: jint,
    gr: jint,
) {
    let mut d = [0.; 12];
    if env.get_double_array_region(axes, 0, &mut d).is_err() {
        return;
    }
    with(id, |s| {
        let pair = s.mode == Mode::Pair;
        s.config = Config {
            left: cal(&d),
            right: cal(&d[6..]),
            deadzone: f64::from(zone) / 100.,
            layout: layout as u32,
            gl: if pair { 0 } else { gl as u32 },
            gr: if pair { 0 } else { gr as u32 },
        };
    });
}
#[no_mangle]
pub extern "system" fn Java_io_github_ns2pro_protocol_Native_reset(
    _: JNIEnv,
    _: JObject,
    id: jlong,
) {
    with(id, |s| {
        s.halves.reset();
        s.seq = Sequence::default();
        let bias = s.tracker.bias;
        s.tracker = Tracker::default();
        s.tracker.bias = bias;
    });
}
#[no_mangle]
pub extern "system" fn Java_io_github_ns2pro_protocol_Native_ready(
    _: JNIEnv,
    _: JObject,
    id: jlong,
    now: jlong,
) -> jboolean {
    with(id, |s| s.halves.ready(now, HZ)).into()
}
#[no_mangle]
pub extern "system" fn Java_io_github_ns2pro_protocol_Native_zero(
    _: JNIEnv,
    _: JObject,
    id: jlong,
    at: jlong,
) -> jboolean {
    with(id, |s| {
        if at > 0 {
            s.tracker.begin(at, HZ)
        } else {
            s.tracker.cancel();
            false
        }
    })
    .into()
}
fn frame(dst: &mut [f64; 24], v: Input) {
    let raw = u32::from_le_bytes([v.right_buttons, v.left_buttons, v.extra & 31, 0]);
    // Android and DSU carry digital triggers in bits 10 and 11. Pad.axes owns Y inversion.
    let buttons =
        v.pad.buttons | if v.pad.lt > 0 { 1024 } else { 0 } | if v.pad.rt > 0 { 2048 } else { 0 };
    dst[..10].copy_from_slice(&[
        raw.into(),
        buttons.into(),
        v.unfiltered_left.x,
        v.unfiltered_left.y,
        v.unfiltered_right.x,
        v.unfiltered_right.y,
        v.left.x,
        v.left.y,
        v.right.x,
        v.right.y,
    ]);
}
impl Session {
    fn ingest(
        &mut self,
        id: i32,
        packet: &[u8],
        at: i64,
        now: i64,
        buttons: bool,
        out: &mut [f64; 24],
    ) -> i32 {
        if !stream::fresh(at, now, HZ) || (id == 5 && !self.seq.accept(packet, at, now, HZ)) {
            return -1;
        }
        let mut result = 2; // Parallel FD2 carries motion only, never button authority.
        if buttons {
            let input = match (self.mode, id) {
                (Mode::Pro, 9) => input::decode(packet, Report::Pro, &self.config),
                (Mode::Pro, 5) => {
                    input::decode(packet, Report::Common { last_power: 0 }, &self.config)
                }
                (Mode::Pair, 7 | 8 | 5) if packet.len() >= 8 => {
                    let sample = self.halves.submit(id as u8, packet, at, HZ, &self.config);
                    for (i, h) in [&self.halves.left, &self.halves.right]
                        .into_iter()
                        .enumerate()
                    {
                        if h.has_power != 0 {
                            out[11 + i] = f64::from(h.power);
                        }
                    }
                    if !self.halves.ready(now, HZ) {
                        return 0;
                    }
                    sample
                }
                _ => None,
            };
            let Some(v) = input else { return -1 };
            if id == 9 {
                out[10] = packet[1].into();
            }
            frame(out, v);
            result = 1;
        }
        if id == 5 {
            let t = &mut self.tracker;
            let event = t.submit_for(packet, at, HZ, self.mode) as u32;
            let a = t.last.accel;
            out[13..].copy_from_slice(&[
                t.gyro.x,
                t.gyro.y,
                t.gyro.z,
                a.x,
                a.y,
                a.z,
                event.into(),
                t.progress,
                t.bias.x,
                t.bias.y,
                t.bias.z,
            ]);
            if !buttons && event == 0 {
                return -1;
            }
        }
        result
    }
}

#[no_mangle]
pub extern "system" fn Java_io_github_ns2pro_protocol_Native_ingest(
    env: JNIEnv,
    _: JObject,
    handle: jlong,
    report: jint,
    data: JByteArray,
    at: jlong,
    now: jlong,
    buttons: jboolean,
    out: JDoubleArray,
) -> jint {
    let Some(packet) = bytes(&env, &data) else {
        return -1;
    };
    let mut values = [0.; 24];
    values[10..13].fill(-1.);
    let Some(result) = with(handle, |s| {
        Some(s.ingest(report, &packet, at, now, buttons != 0, &mut values))
    }) else {
        return -1;
    };
    if result >= 0 && env.set_double_array_region(out, 0, &values).is_err() {
        return -1;
    }
    result
}
#[no_mangle]
pub extern "system" fn Java_io_github_ns2pro_protocol_Native_rumble(
    env: JNIEnv,
    _: JObject,
    report: jint,
    seq: jint,
    gain: jdouble,
    ll: jdouble,
    lh: jdouble,
    rl: jdouble,
    rh: jdouble,
) -> jbyteArray {
    let packet = haptics::Frame {
        left: haptics::Motor::bands(ll, lh),
        right: haptics::Motor::bands(rl, rh),
    }
    .encode(seq as u8, gain);
    match report {
        9 => array(&env, &packet),
        7 | 8 => joy::rumble(&packet, report == 7).map_or(ptr::null_mut(), |d| array(&env, &d)),
        _ => ptr::null_mut(),
    }
}
