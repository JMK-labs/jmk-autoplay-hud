@ AGPL-3.0 (see LICENSE and NOTICE.md).

    .syntax unified
    .thumb
    .text

    .globl aa_wired_utf8_road
    .type aa_wired_utf8_road, %function
    .thumb_func
aa_wired_utf8_road:
    push    {r4, r5, r7, lr}
    ldr.w   r4, [r10, #0x14]
    ldr.w   r5, [r10, #0x10]
    cmp     r4, #0
    beq     .Lpassthrough
    cmp     r5, r4
    blo     .Lpassthrough
    subs    r5, r5, r4
    cmp     r5, #96
    bls     .Lpassthrough

    adr     r0, off_path
    movs    r1, #0
    movs    r7, #33
    svc     #0
    cmp     r0, #0
    beq     .Lpassthrough

    mov     r0, r4
    mov     r1, r5
    bl      .Lclamp96

    sub     sp, sp, #104
    mov     r1, sp
    movs    r2, #0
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
    strb    r3, [r1, r0]

    ldr     r0, [sp, #0x98]
    mov     r1, sp
    ldr     r2, [r0]
    ldr.w   r3, [r2, #0x29c]
    blx     r3
    add     sp, sp, #104
    b       .Lret

.Lpassthrough:
    ldr     r0, [sp, #0x30]
    mov     r1, r4
    ldr     r2, [r0]
    ldr.w   r3, [r2, #0x29c]
    blx     r3

.Lret:
    pop     {r4, r5, r7, lr}
    adr     r2, base
    ldr     r3, [r2, #0]
    add     r3, r3, r2
    bx      r3

    .globl jmk_utf8_clamp96
    .type jmk_utf8_clamp96, %function
    .thumb_func
jmk_utf8_clamp96:
.Lclamp96:
    cmp     r1, #96
    bhi     .Lscan_init
    mov     r0, r1
    bx      lr
.Lscan_init:
    mov     r2, r0
    movs    r0, #96
.Lscan_loop:
    ldrb    r3, [r2, r0]
    and.w   r3, r3, #0xc0
    cmp     r3, #0x80
    bne     .Lscan_done
    subs    r0, r0, #1
    bne     .Lscan_loop
.Lscan_done:
    bx      lr

    .align  2
base:
    .word   0
off_path:
    .asciz  "/data/local/tmp/jmk-autoplay/aa-utf8-off"
    .balign 4, 0
