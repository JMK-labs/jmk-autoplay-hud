@ AGPL-3.0 (see LICENSE and NOTICE.md).
    .syntax unified
    .thumb
    .text
    .globl aav
    .type aav, %function
    .thumb_func
aav:
    push    {r0-r3, r12, lr}
    sub     sp, sp, #16
    movs    r3, #0
    movs    r6, #6
    movs    r7, #1
    push    {r3, r6, r7}
    adr     r0, path
    movs    r1, #0
    movs    r7, #5
    svc     #0
    cmp     r0, #0
    blt     .Ldefault
    mov     r12, r0
    add     r1, sp, #12
    movs    r2, #4
    movs    r7, #3
    svc     #0
    mov     r2, r0
    mov     r0, r12
    movs    r7, #6
    push    {r2}
    svc     #0
    pop     {r2}
    cmp     r2, #3
    blt     .Ldefault
    ldrb    r0, [sp, #12]
    ldrb    r1, [sp, #13]
    ldrb    r2, [sp, #14]
    cmp     r1, #0x2e
    bne     .Ldefault
    cmp     r0, #0x31
    bne     .Lsix
    cmp     r2, #0x36
    bne     .Ldefault
    movs    r3, #1
    movs    r6, #6
    movs    r7, #1
    b       .Lgot
.Lsix:
    cmp     r0, #0x36
    bne     .Ldefault
    cmp     r2, #0x31
    bne     .Ldefault
    movs    r3, #1
    movs    r6, #1
    movs    r7, #6
.Lgot:
    add     sp, sp, #12
    b       .Lwrite
.Ldefault:
    pop     {r3, r6, r7}
.Lwrite:
    movs    r0, #0
    strb    r0, [r4, #0]
    strb    r0, [r4, #2]
    strb    r0, [r4, #4]
    movs    r0, #1
    strb    r0, [r4, #1]
    strb    r7, [r4, #3]
    strb    r6, [r4, #5]
    str     r3, [sp, #0]
    str     r7, [sp, #4]
    str     r6, [sp, #8]
    movs    r0, #0
    movs    r1, #5
    adr     r2, tag
    adr     r3, fmt
    adr     r12, base
    push    {r0}
    ldr     r0, [r12, #4]
    add     r12, r12, r0
    pop     {r0}
    blx     r12
    add     sp, sp, #16
    pop     {r0-r3, r12, lr}
    mov     r1, r4
    movs    r2, #6
    adr     r0, base
    ldr     r3, [r0, #0]
    add     r3, r3, r0
    bx      r3
    .align  2
base:
    .word   0
    .word   0
path:
    .asciz  "/data/local/tmp/jmk-autoplay/aa-version"
tag:
    .asciz  "JMKHUD"
fmt:
    .asciz  "aav read=%d v=%d.%d"
    .align  2
