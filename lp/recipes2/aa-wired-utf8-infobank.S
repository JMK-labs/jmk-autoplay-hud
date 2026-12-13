@ jmk-autoplay-hud (AGPL-3.0, as this package; clean-room JMK code):
@ UTF-8 character-boundary safe 96-byte clamp for Android Auto road names in
@ libautoreceiver_infobank.so NavigationStatusCallbacks::navigationNextTurnCallback.
@
@ Hook site: navigationNextTurnCallback+0x48 (replaces ldr r0,[sp,#0x20] + ldr.w r1,[r10,#0x14]
@ via Thumb-2 b.w) and returns to navigationNextTurnCallback+0x56 (ldr r1,[sp,#0x50]) with the
@ jstring returned by env->NewStringUTF in r0 and all callee-saved registers / sp preserved.
@
@ On entry (stock function state at cb+0x48):
@   [sp, #0x20] = JNIEnv* env
@   r10         = const std::string* road (STLport: +0x14 = _M_start, +0x10 = _M_finish)
@   r5..r9, lr  = live caller state (must be preserved)
@
@ Behavior:
@   - Fast path (null, invalid span, or len <= 96): zero syscalls, zero copies; calls
@     env->NewStringUTF(env, road._M_start) directly.
@   - Slow path (len > 96): checks kill-switch file /data/local/tmp/jmk-autoplay/aa-utf8-off
@     via ARM EABI access(path, F_OK=0) (r7 = 33). If present (rv == 0), falls back to the
@     unmodified pass-through. Otherwise computes the largest safe UTF-8 boundary n <= 96 by
@     stepping back over UTF-8 continuation bytes ((byte & 0xC0) == 0x80), copies n bytes into
@     an 8-byte-aligned 104-byte stack buffer with NUL terminator at buf[n], and calls
@     env->NewStringUTF(env, buf).
@
@ One link word at `base` (written by so-port v2: (target | 1) - base):
@   base+0 -> cb+0x56 (Thumb)

    .syntax unified
    .thumb
    .text

    .globl aa_wired_utf8_road
    .type aa_wired_utf8_road, %function
    .thumb_func
aa_wired_utf8_road:
    push    {r4, r5, r7, lr}            @ sp -= 16 (stays 8-byte aligned); old [sp,#0x20] -> [sp,#0x30]
    ldr.w   r4, [r10, #0x14]            @ r4 = road._M_start (const char*)
    ldr.w   r5, [r10, #0x10]            @ r5 = road._M_finish
    cmp     r4, #0
    beq     .Lpassthrough
    cmp     r5, r4
    blo     .Lpassthrough               @ guard against malformed finish < start
    subs    r5, r5, r4                  @ r5 = byte length
    cmp     r5, #96
    bls     .Lpassthrough               @ <= 96 bytes: fast pass-through

    @ Kill-switch: if /data/local/tmp/jmk-autoplay/aa-utf8-off exists, bypass clamp
    adr     r0, off_path
    movs    r1, #0                      @ F_OK
    movs    r7, #33                     @ __NR_access (ARM Linux EABI)
    svc     #0
    cmp     r0, #0
    beq     .Lpassthrough

    @ Compute safe UTF-8 boundary length n in [0..96]
    mov     r0, r4
    mov     r1, r5
    bl      .Lclamp96                   @ r0 = safe_len

    @ Copy safe_len bytes + NUL into 104-byte stack buffer (8-byte aligned)
    sub     sp, sp, #104                @ old [sp,#0x20] -> [sp,#0x98]
    mov     r1, sp                      @ dst = sp
    movs    r2, #0                      @ i = 0
    cmp     r0, #0
    beq     .Lnul
.Lcopy:
    ldrb    r3, [r4, r2]
    strb    r3, [r1, r2]
    adds    r2, r2, #1
    cmp     r2, r0
    blo     .Lcopy
.Lnul:
    movs    r3, #0
    strb    r3, [r1, r0]                @ dst[safe_len] = '\0'

    ldr     r0, [sp, #0x98]             @ env = original [sp,#0x20]
    mov     r1, sp                      @ cstr = dst
    ldr     r2, [r0]                    @ *env
    ldr.w   r3, [r2, #0x29c]            @ JNINativeInterface::NewStringUTF
    blx     r3                          @ r0 = jstring
    add     sp, sp, #104
    b       .Lret

.Lpassthrough:
    ldr     r0, [sp, #0x30]             @ env = original [sp,#0x20]
    mov     r1, r4                      @ cstr = road._M_start
    ldr     r2, [r0]                    @ *env
    ldr.w   r3, [r2, #0x29c]            @ JNINativeInterface::NewStringUTF
    blx     r3                          @ r0 = jstring

.Lret:
    pop     {r4, r5, r7, lr}            @ sp restored to entry value; r0 holds jstring
    adr     r2, base
    ldr     r3, [r2, #0]                @ rel offset to cb+0x56 | 1
    add     r3, r3, r2
    bx      r3

    .globl jmk_utf8_clamp96
    .type jmk_utf8_clamp96, %function
    .thumb_func
jmk_utf8_clamp96:
.Lclamp96:
    @ uint32_t jmk_utf8_clamp96(const uint8_t *src, uint32_t len)
    @ Returns largest n <= min(len, 96) ending on a valid UTF-8 code-point boundary.
    cmp     r1, #96
    bhi     .Lscan_init
    mov     r0, r1
    bx      lr
.Lscan_init:
    mov     r2, r0                      @ r2 = src
    movs    r0, #96                     @ n = 96
.Lscan_loop:
    ldrb    r3, [r2, r0]                @ inspect src[n]
    and.w   r3, r3, #0xc0               @ test continuation pattern 10xxxxxx (0x80..0xBF)
    cmp     r3, #0x80
    bne     .Lscan_done
    subs    r0, r0, #1
    bne     .Lscan_loop
.Lscan_done:
    bx      lr

    .align  2
base:
    .word   0                           @ link: cb+0x56 rel base thumb
off_path:
    .asciz  "/data/local/tmp/jmk-autoplay/aa-utf8-off"
    .balign 4, 0
