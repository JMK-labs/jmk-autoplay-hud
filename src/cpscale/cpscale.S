@ AGPL-3.0 (see LICENSE and NOTICE.md).
    .syntax unified
    .thumb
    .text
    .globl cpscale_hook
    .type cpscale_hook, %function
    .thumb_func

    .equ L_RET,             0
    .equ L_DICT_SET,        4
    .equ L_DICT_GET,        8
    .equ L_DICT_CREATE,     12
    .equ L_DICT_SET_I64,    16
    .equ L_DICT_GET_I64,    20
    .equ L_DICT_TYPEID,     24
    .equ L_ARR_CREATE,      28
    .equ L_ARR_COUNT,       32
    .equ L_ARR_APPEND,      36
    .equ L_ARR_GET_TYPED,   40
    .equ L_ARR_TYPEID,      44
    .equ L_CF_TYPEID,       48
    .equ L_CF_RELEASE,      52
    .equ L_STR_CREATE,      56
    .equ L_INST_VCB,        60
    .equ L_INST_KCB,        64
    .equ L_INST_ACB,        68
    .equ L_INST_BFALSE,     72

    .equ S_BUF,             0
    .equ S_ERR,             64
    .equ S_WPX,             68
    .equ S_HPX,             72
    .equ S_WMM,             76
    .equ S_HMM,             80
    .equ S_NWMM,            84
    .equ S_NHMM,            88
    .equ S_PCT,             92
    .equ S_D0,              96
    .equ S_KCB,             100
    .equ S_VCB,             104
    .equ S_ACB,             108
    .equ S_FALSE,           112
    .equ S_SAFE,            116
    .equ S_VAREA,           120
    .equ S_ADJ,             124
    .equ FRAME_SZ,          128

cpscale_hook:
    push.w  {r0-r11, r12, lr}
    sub     sp, sp, #FRAME_SZ
    mov     r4, r2
    mov     r8, r6
    adr.w   r10, link_base

    adr.w   r0, str_cfg_path
    movs    r1, #0
    movs    r2, #0
    movs    r7, #5
    svc     #0
    cmp     r0, #0
    blt.w   .Ldone
    mov     r5, r0
    mov     r0, r5
    add     r1, sp, #S_BUF
    movs    r2, #31
    movs    r7, #3
    svc     #0
    mov     r6, r0
    mov     r0, r5
    movs    r7, #6
    svc     #0
    cmp     r6, #4
    blt.w   .Ldone
    add     r1, sp, #S_BUF
    movs    r0, #0
    strb    r0, [r1, r6]

    movs    r2, #0
    movs    r3, #0
.Lparse_pct:
    ldrb    r0, [r1], #1
    cmp     r0, #0x20
    beq     .Lparse_split
    subs    r0, r0, #0x30
    cmp     r0, #9
    bhi.w   .Ldone
    movs    r5, #10
    mla     r2, r2, r5, r0
    adds    r3, r3, #1
    cmp     r3, #3
    bhi.w   .Ldone
    b       .Lparse_pct

.Lparse_split:
    cmp     r3, #2
    blt.w   .Ldone
    ldrb    r0, [r1]
    cmp     r0, #0x30
    bne.w   .Ldone
    ldrb    r0, [r1, #1]
    cmp     r0, #0
    beq     .Lcheck_pct
    cmp     r0, #10
    beq     .Lcheck_pct
    cmp     r0, #13
    beq     .Lcheck_pct
    cmp     r0, #0x20
    bne.w   .Ldone

.Lcheck_pct:
    cmp     r2, #80
    beq     .Lpct_ok
    cmp     r2, #70
    beq     .Lpct_ok
    cmp     r2, #50
    bne.w   .Ldone
.Lpct_ok:
    str     r2, [sp, #S_PCT]

    cmp     r4, #0
    beq.w   .Ldone
    mov     r0, r4
    ldr     r12, [r10, #L_CF_TYPEID]
    add     r12, r10, r12
    blx     r12
    mov     r5, r0
    ldr     r12, [r10, #L_ARR_TYPEID]
    add     r12, r10, r12
    blx     r12
    cmp     r5, r0
    bne.w   .Ldone

    mov     r0, r4
    ldr     r12, [r10, #L_ARR_COUNT]
    add     r12, r10, r12
    blx     r12
    cmp     r0, #1
    blt.w   .Ldone

    ldr     r12, [r10, #L_DICT_TYPEID]
    add     r12, r10, r12
    blx     r12
    mov     r2, r0
    movs    r0, #0
    str     r0, [sp, #S_ERR]
    mov     r0, r4
    movs    r1, #0
    add     r3, sp, #S_ERR
    ldr     r12, [r10, #L_ARR_GET_TYPED]
    add     r12, r10, r12
    blx     r12
    cmp     r0, #0
    beq.w   .Ldone
    ldr     r1, [sp, #S_ERR]
    cmp     r1, #0
    bne.w   .Ldone
    mov     r4, r0
    str     r0, [sp, #S_D0]

    adr.w   r0, str_viewAreas
    bl      mk_str
    cmp     r0, #0
    beq.w   .Ldone
    mov     r5, r0
    mov     r0, r4
    mov     r1, r5
    ldr     r12, [r10, #L_DICT_GET]
    add     r12, r10, r12
    blx     r12
    mov     r6, r0
    mov     r0, r5
    ldr     r12, [r10, #L_CF_RELEASE]
    add     r12, r10, r12
    blx     r12
    cmp     r6, #0
    bne.w   .Ldone

    mov     r0, r4
    adr.w   r1, str_widthPixels
    bl      dict_get_pos32
    cmp     r0, #0
    beq.w   .Ldone
    str     r0, [sp, #S_WPX]

    mov     r0, r4
    adr.w   r1, str_heightPixels
    bl      dict_get_pos32
    cmp     r0, #0
    beq.w   .Ldone
    str     r0, [sp, #S_HPX]

    mov     r0, r4
    adr.w   r1, str_widthPhysical
    bl      dict_get_pos32
    cmp     r0, #0
    beq.w   .Ldone
    str     r0, [sp, #S_WMM]

    mov     r0, r4
    adr.w   r1, str_heightPhysical
    bl      dict_get_pos32
    cmp     r0, #0
    beq.w   .Ldone
    str     r0, [sp, #S_HMM]

    movs    r0, #L_INST_VCB
    bl      decode_got
    cmp     r0, #0
    beq.w   .Ldone
    str     r0, [sp, #S_VCB]

    movs    r0, #L_INST_KCB
    bl      decode_got
    cmp     r0, #0
    beq.w   .Ldone
    str     r0, [sp, #S_KCB]

    movs    r0, #L_INST_ACB
    bl      decode_got
    cmp     r0, #0
    beq.w   .Ldone
    str     r0, [sp, #S_ACB]

    movs    r0, #L_INST_BFALSE
    bl      decode_got
    cmp     r0, #0
    beq.w   .Ldone
    ldr     r0, [r0]
    cmp     r0, #0
    beq.w   .Ldone
    str     r0, [sp, #S_FALSE]

    ldr     r1, [sp, #S_PCT]
    lsrs    r2, r1, #1
    movs    r3, #100
    ldr     r0, [sp, #S_WMM]
    mla     r0, r0, r3, r2
    bl      udiv32
    cmp     r0, #0
    beq.w   .Ldone
    str     r0, [sp, #S_NWMM]

    ldr     r1, [sp, #S_PCT]
    lsrs    r2, r1, #1
    movs    r3, #100
    ldr     r0, [sp, #S_HMM]
    mla     r0, r0, r3, r2
    bl      udiv32
    cmp     r0, #0
    beq.w   .Ldone
    str     r0, [sp, #S_NHMM]

    add     r0, sp, #S_BUF
    ldr     r1, [sp, #S_PCT]
    bl      fmt_u32
    movs    r1, #0x20
    strb    r1, [r0], #1
    ldr     r1, [sp, #S_WPX]
    bl      fmt_u32
    movs    r1, #0x20
    strb    r1, [r0], #1
    ldr     r1, [sp, #S_HPX]
    bl      fmt_u32
    movs    r1, #0x20
    strb    r1, [r0], #1
    ldr     r1, [sp, #S_WMM]
    bl      fmt_u32
    movs    r1, #0x20
    strb    r1, [r0], #1
    ldr     r1, [sp, #S_HMM]
    bl      fmt_u32
    movs    r1, #0x20
    strb    r1, [r0], #1
    ldr     r1, [sp, #S_NWMM]
    bl      fmt_u32
    movs    r1, #0x20
    strb    r1, [r0], #1
    ldr     r1, [sp, #S_NHMM]
    bl      fmt_u32
    movs    r1, #10
    strb    r1, [r0], #1
    add     r1, sp, #S_BUF
    subs    r6, r0, r1

    adr.w   r0, str_hit_path
    movw    r1, #0x0241
    movw    r2, #0x01a4
    movs    r7, #5
    svc     #0
    cmp     r0, #0
    blt     .Lafter_hit_write
    mov     r5, r0
    mov     r0, r5
    add     r1, sp, #S_BUF
    mov     r2, r6
    movs    r7, #4
    svc     #0
    mov     r0, r5
    movs    r7, #6
    svc     #0
.Lafter_hit_write:

    movs    r0, #0
    str     r0, [sp, #S_SAFE]
    str     r0, [sp, #S_VAREA]
    str     r0, [sp, #S_ADJ]

    movs    r0, #0
    movs    r1, #0
    ldr     r2, [sp, #S_KCB]
    ldr     r3, [sp, #S_VCB]
    ldr     r12, [r10, #L_DICT_CREATE]
    add     r12, r10, r12
    blx     r12
    cmp     r0, #0
    beq.w   .Lcleanup_fail
    str     r0, [sp, #S_SAFE]

    movs    r0, #0
    movs    r1, #0
    ldr     r2, [sp, #S_KCB]
    ldr     r3, [sp, #S_VCB]
    ldr     r12, [r10, #L_DICT_CREATE]
    add     r12, r10, r12
    blx     r12
    cmp     r0, #0
    beq.w   .Lcleanup_fail
    str     r0, [sp, #S_VAREA]

    movs    r0, #0
    movs    r1, #0
    ldr     r2, [sp, #S_ACB]
    ldr     r12, [r10, #L_ARR_CREATE]
    add     r12, r10, r12
    blx     r12
    cmp     r0, #0
    beq.w   .Lcleanup_fail
    str     r0, [sp, #S_ADJ]

    movs    r0, #0
    movs    r1, #0
    ldr     r2, [sp, #S_ACB]
    ldr     r12, [r10, #L_ARR_CREATE]
    add     r12, r10, r12
    blx     r12
    cmp     r0, #0
    beq.w   .Lcleanup_fail
    mov     r9, r0

    ldr     r5, [sp, #S_SAFE]
    mov     r0, r5
    adr.w   r1, str_widthPixels
    ldr     r2, [sp, #S_WPX]
    bl      dict_set_i64
    mov     r0, r5
    adr.w   r1, str_heightPixels
    ldr     r2, [sp, #S_HPX]
    bl      dict_set_i64
    mov     r0, r5
    adr.w   r1, str_originXPixels
    movs    r2, #0
    bl      dict_set_i64
    mov     r0, r5
    adr.w   r1, str_originYPixels
    movs    r2, #0
    bl      dict_set_i64
    mov     r0, r5
    adr.w   r1, str_drawUIOutsideSafeArea
    ldr     r2, [sp, #S_FALSE]
    bl      dict_set_val

    ldr     r6, [sp, #S_VAREA]
    mov     r0, r6
    adr.w   r1, str_widthPixels
    ldr     r2, [sp, #S_WPX]
    bl      dict_set_i64
    mov     r0, r6
    adr.w   r1, str_heightPixels
    ldr     r2, [sp, #S_HPX]
    bl      dict_set_i64
    mov     r0, r6
    adr.w   r1, str_originXPixels
    movs    r2, #0
    bl      dict_set_i64
    mov     r0, r6
    adr.w   r1, str_originYPixels
    movs    r2, #0
    bl      dict_set_i64
    mov     r0, r6
    adr.w   r1, str_safeArea
    mov     r2, r5
    bl      dict_set_val
    mov     r0, r6
    adr.w   r1, str_viewAreaStatusBarEdge
    movs    r2, #0
    bl      dict_set_i64
    mov     r0, r6
    adr.w   r1, str_viewAreaSupportsFocusTransfer
    ldr     r2, [sp, #S_FALSE]
    bl      dict_set_val
    mov     r0, r6
    adr.w   r1, str_viewAreaTransitionControl
    movs    r2, #0
    bl      dict_set_i64
    mov     r0, r6
    adr.w   r1, str_adjacentViewAreas
    ldr     r2, [sp, #S_ADJ]
    bl      dict_set_val

    mov     r0, r9
    mov     r1, r6
    ldr     r12, [r10, #L_ARR_APPEND]
    add     r12, r10, r12
    blx     r12

    mov     r0, r5
    ldr     r12, [r10, #L_CF_RELEASE]
    add     r12, r10, r12
    blx     r12
    ldr     r0, [sp, #S_ADJ]
    ldr     r12, [r10, #L_CF_RELEASE]
    add     r12, r10, r12
    blx     r12
    mov     r0, r6
    ldr     r12, [r10, #L_CF_RELEASE]
    add     r12, r10, r12
    blx     r12

    mov     r0, r4
    adr.w   r1, str_widthPhysical
    ldr     r2, [sp, #S_NWMM]
    bl      dict_set_i64
    mov     r0, r4
    adr.w   r1, str_heightPhysical
    ldr     r2, [sp, #S_NHMM]
    bl      dict_set_i64
    mov     r0, r4
    adr.w   r1, str_viewAreas
    mov     r2, r9
    bl      dict_set_val
    mov     r0, r9
    ldr     r12, [r10, #L_CF_RELEASE]
    add     r12, r10, r12
    blx     r12
    mov     r0, r4
    adr.w   r1, str_initialViewArea
    movs    r2, #0
    bl      dict_set_i64
    mov     r0, r4
    adr.w   r1, str_cornerMasks
    ldr     r2, [sp, #S_FALSE]
    bl      dict_set_val
    b       .Ldone

.Lcleanup_fail:
    adr.w   r0, str_hit_path
    movs    r7, #10
    svc     #0
    ldr     r0, [sp, #S_SAFE]
    cmp     r0, #0
    beq     1f
    ldr     r12, [r10, #L_CF_RELEASE]
    add     r12, r10, r12
    blx     r12
1:  ldr     r0, [sp, #S_VAREA]
    cmp     r0, #0
    beq     2f
    ldr     r12, [r10, #L_CF_RELEASE]
    add     r12, r10, r12
    blx     r12
2:  ldr     r0, [sp, #S_ADJ]
    cmp     r0, #0
    beq     .Ldone
    ldr     r12, [r10, #L_CF_RELEASE]
    add     r12, r10, r12
    blx     r12

.Ldone:
    add     sp, sp, #FRAME_SZ
    pop.w   {r0-r11, r12, lr}
    push    {r12, lr}
    adr.w   r12, link_base
    ldr     r3, [r12, #L_DICT_SET]
    add     r3, r12, r3
    blx     r3
    pop     {r12, lr}
    adr.w   r12, link_base
    ldr     r3, [r12, #L_RET]
    add     r3, r12, r3
    bx      r3


mk_str:
    push    {r4, lr}
    mov     r1, r0
    movs    r0, #0
    mov.w   r2, #0x100
    movt    r2, #0x800
    ldr     r12, [r10, #L_STR_CREATE]
    add     r12, r10, r12
    blx     r12
    pop     {r4, pc}

dict_get_pos32:
    push    {r4, r5, r6, lr}
    sub     sp, sp, #8
    mov     r4, r0
    mov     r0, r1
    bl      mk_str
    cmp     r0, #0
    beq     .Lgp_zero
    mov     r5, r0
    movs    r0, #0
    str     r0, [sp, #0]
    mov     r0, r4
    mov     r1, r5
    add     r2, sp, #0
    ldr     r12, [r10, #L_DICT_GET_I64]
    add     r12, r10, r12
    blx     r12
    mov     r4, r0
    mov     r6, r1
    mov     r0, r5
    ldr     r12, [r10, #L_CF_RELEASE]
    add     r12, r10, r12
    blx     r12
    ldr     r0, [sp, #0]
    cmp     r0, #0
    bne     .Lgp_zero
    cmp     r6, #0
    bne     .Lgp_zero
    cmp     r4, #1
    blt     .Lgp_zero
    movw    r1, #10000
    cmp     r4, r1
    bgt     .Lgp_zero
    mov     r0, r4
    add     sp, sp, #8
    pop     {r4, r5, r6, pc}
.Lgp_zero:
    movs    r0, #0
    add     sp, sp, #8
    pop     {r4, r5, r6, pc}

dict_set_i64:
    push    {r4, r5, r6, lr}
    mov     r4, r0
    mov     r6, r2
    mov     r0, r1
    bl      mk_str
    cmp     r0, #0
    beq     1f
    mov     r5, r0
    mov     r0, r4
    mov     r1, r5
    mov     r2, r6
    movs    r3, #0
    ldr     r12, [r10, #L_DICT_SET_I64]
    add     r12, r10, r12
    blx     r12
    mov     r0, r5
    ldr     r12, [r10, #L_CF_RELEASE]
    add     r12, r10, r12
    blx     r12
1:  pop     {r4, r5, r6, pc}

dict_set_val:
    push    {r4, r5, r6, lr}
    mov     r4, r0
    mov     r6, r2
    mov     r0, r1
    bl      mk_str
    cmp     r0, #0
    beq     1f
    mov     r5, r0
    mov     r0, r4
    mov     r1, r5
    mov     r2, r6
    ldr     r12, [r10, #L_DICT_SET]
    add     r12, r10, r12
    blx     r12
    mov     r0, r5
    ldr     r12, [r10, #L_CF_RELEASE]
    add     r12, r10, r12
    blx     r12
1:  pop     {r4, r5, r6, pc}

decode_got:
    ldr     r1, [r10, r0]
    add     r1, r10, r1
    ldrh    r2, [r1]
    lsrs    r3, r2, #11
    cmp     r3, #9
    bne     .Ldg_t32
    and     r2, r2, #0xff
    lsls    r2, r2, #2
    b       .Ldg_load
.Ldg_t32:
    ldrh    r2, [r1, #2]
    bfc     r2, #12, #20
.Ldg_load:
    adds    r1, r1, #4
    bic     r1, r1, #3
    ldr     r3, [r1, r2]
    ldr     r0, [r8, r3]
    bx      lr

udiv32:
    cmp     r1, #0
    beq     .Lud_zero
    movs    r2, #0
    movs    r3, #1
.Lud_align:
    cmp     r1, r0
    bhs     .Lud_loop
    tst     r1, #0x80000000
    bne     .Lud_loop
    lsls    r1, r1, #1
    lsls    r3, r3, #1
    b       .Lud_align
.Lud_loop:
    cmp     r0, r1
    blo     1f
    subs    r0, r0, r1
    orrs    r2, r2, r3
1:  lsrs    r1, r1, #1
    lsrs    r3, r3, #1
    bne     .Lud_loop
    mov     r0, r2
    bx      lr
.Lud_zero:
    movs    r0, #0
    bx      lr

fmt_u32:
    push    {r4, r5, r6, lr}
    sub     sp, sp, #16
    mov     r4, r0
    mov     r5, r1
    movs    r6, #0
.Lfu_div:
    mov     r0, r5
    movs    r1, #10
    bl      udiv32
    movs    r2, #10
    mls     r1, r0, r2, r5
    adds    r1, r1, #0x30
    strb    r1, [sp, r6]
    adds    r6, r6, #1
    mov     r5, r0
    cmp     r5, #0
    bne     .Lfu_div
.Lfu_rev:
    subs    r6, r6, #1
    ldrb    r1, [sp, r6]
    strb    r1, [r4], #1
    cmp     r6, #0
    bne     .Lfu_rev
    mov     r0, r4
    add     sp, sp, #16
    pop     {r4, r5, r6, pc}

    .align  2
link_base:
    .word   0
    .word   0
    .word   0
    .word   0
    .word   0
    .word   0
    .word   0
    .word   0
    .word   0
    .word   0
    .word   0
    .word   0
    .word   0
    .word   0
    .word   0
    .word   0
    .word   0
    .word   0
    .word   0

str_cfg_path:
    .asciz  "/data/local/tmp/jmk-autoplay-hud/run/cp-scale"
str_hit_path:
    .asciz  "/data/local/tmp/jmk-autoplay-hud/run/cp-scale-hit"
str_viewAreas:
    .asciz  "viewAreas"
str_widthPixels:
    .asciz  "widthPixels"
str_heightPixels:
    .asciz  "heightPixels"
str_widthPhysical:
    .asciz  "widthPhysical"
str_heightPhysical:
    .asciz  "heightPhysical"
str_originXPixels:
    .asciz  "originXPixels"
str_originYPixels:
    .asciz  "originYPixels"
str_drawUIOutsideSafeArea:
    .asciz  "drawUIOutsideSafeArea"
str_safeArea:
    .asciz  "safeArea"
str_viewAreaStatusBarEdge:
    .asciz  "viewAreaStatusBarEdge"
str_viewAreaSupportsFocusTransfer:
    .asciz  "viewAreaSupportsFocusTransfer"
str_viewAreaTransitionControl:
    .asciz  "viewAreaTransitionControl"
str_adjacentViewAreas:
    .asciz  "adjacentViewAreas"
str_initialViewArea:
    .asciz  "initialViewArea"
str_cornerMasks:
    .asciz  "cornerMasks"
    .align  2
