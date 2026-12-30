@ jmk-autoplay-hud (AGPL-3.0, JMK clean-room): CarPlay /info display scaling + viewAreas hook for libCarPlayCore.so.
@ Hooked at AirPlayCopyServerInfo+0x126 (replaces `blx CFDictionarySetValue@plt` for the "displays" array).
@ On entry: r0 = infoDict (r5), r1 = CFSTR("displays") (r9), r2 = displays CFArrayRef (r11), r6 = _GLOBAL_OFFSET_TABLE_.
@ Behavior:
@   1. Reads /data/local/tmp/jmk-autoplay-hud/run/cp-scale ("<pct> <split>\n") via raw Linux syscalls (open/read/close).
@      If missing, unreadable, split != 0, or pct not in {80, 70, 50}: skips all CF calls and jumps directly to stock
@      CFDictionarySetValue(r0, r1, r2), leaving /info 100% bit-for-bit identical to stock.
@   2. Validates displays is a non-empty CFArray whose element 0 (d0) is a CFDictionary without an existing "viewAreas" key,
@      and reads positive int64 widthPixels, heightPixels, widthPhysical, heightPhysical (each in 1..10000).
@   3. Resolves kCFLDictionary{Key,Value}CallBacksCFLTypes, kCFLArrayCallBacksCFLTypes, and kCFLBooleanFalse dynamically
@      from the verified stock literal-pool loads + GOT base (r6).
@   4. Builds safeArea, adjacentViewAreas, viewArea, and viewAreas (all-or-nothing: d0 is untouched if any alloc fails),
@      computes newWMm = (wMm * 100 + pct / 2) / pct and newHMm = (hMm * 100 + pct / 2) / pct, updates d0, and releases
@      every temporary CF reference (zero refcount leaks).
@   5. Writes hit marker /data/local/tmp/jmk-autoplay-hud/run/cp-scale-hit ("<pct> <wPx> <hPx> <wMm> <hMm> <newWMm> <newHMm>\n").
@   6. Calls stock CFDictionarySetValue(r0, r1, r2) and returns to AirPlayCopyServerInfo+0x12a (Thumb).
    .syntax unified
    .thumb
    .text
    .globl cpscale_hook
    .type cpscale_hook, %function
    .thumb_func

    @ Link table offsets relative to link_base (19 words = 76 bytes)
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

    @ Stack frame layout (128 bytes, 8-byte aligned)
    .equ S_BUF,             0       @ 64 bytes: config read / hit write scratch
    .equ S_ERR,             64      @ int32 OSStatus
    .equ S_WPX,             68      @ widthPixels
    .equ S_HPX,             72      @ heightPixels
    .equ S_WMM,             76      @ stock widthPhysical
    .equ S_HMM,             80      @ stock heightPhysical
    .equ S_NWMM,            84      @ scaled widthPhysical
    .equ S_NHMM,            88      @ scaled heightPhysical
    .equ S_PCT,             92      @ pct in {80, 70, 50}
    .equ S_D0,              96      @ displays[0]
    .equ S_KCB,             100     @ &kCFLDictionaryKeyCallBacksCFLTypes
    .equ S_VCB,             104     @ &kCFLDictionaryValueCallBacksCFLTypes
    .equ S_ACB,             108     @ &kCFLArrayCallBacksCFLTypes
    .equ S_FALSE,           112     @ kCFLBooleanFalse (CFBooleanRef)
    .equ S_SAFE,            116     @ safeArea dict
    .equ S_VAREA,           120     @ viewArea dict
    .equ S_ADJ,             124     @ adjacentViewAreas array
    .equ FRAME_SZ,          128

cpscale_hook:
    push.w  {r0-r11, r12, lr}       @ 14 regs = 56 bytes (8-byte aligned)
    sub     sp, sp, #FRAME_SZ
    mov     r4, r2                  @ r4 = displays CFArrayRef
    mov     r8, r6                  @ r8 = _GLOBAL_OFFSET_TABLE_
    adr.w   r10, link_base          @ r10 = link_base

    @ ---- Step 1: read /data/local/tmp/jmk-autoplay-hud/run/cp-scale ("<pct> <split>\n") ----
    adr.w   r0, str_cfg_path
    movs    r1, #0                  @ O_RDONLY
    movs    r2, #0
    movs    r7, #5                  @ SYS_open
    svc     #0
    cmp     r0, #0
    blt.w   .Ldone
    mov     r5, r0                  @ fd
    mov     r0, r5
    add     r1, sp, #S_BUF
    movs    r2, #31
    movs    r7, #3                  @ SYS_read
    svc     #0
    mov     r6, r0                  @ n
    mov     r0, r5
    movs    r7, #6                  @ SYS_close
    svc     #0
    cmp     r6, #4
    blt.w   .Ldone
    add     r1, sp, #S_BUF
    movs    r0, #0
    strb    r0, [r1, r6]            @ NUL terminate

    @ Parse decimal pct until space ' '
    movs    r2, #0                  @ pct = 0
    movs    r3, #0                  @ digit count
.Lparse_pct:
    ldrb    r0, [r1], #1
    cmp     r0, #0x20               @ ' '
    beq     .Lparse_split
    subs    r0, r0, #0x30           @ '0'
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
    ldrb    r0, [r1]                @ split digit: must be '0'
    cmp     r0, #0x30
    bne.w   .Ldone
    @ Next char must be '\n', '\r', ' ', or NUL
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

    @ ---- Step 2: validate displays CFArray and extract displays[0] CFDictionary ----
    cmp     r4, #0
    beq.w   .Ldone
    mov     r0, r4
    ldr     r12, [r10, #L_CF_TYPEID]
    add     r12, r10, r12
    blx     r12
    mov     r5, r0                  @ typeID(displays)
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
    mov     r2, r0                  @ dictTypeID
    movs    r0, #0
    str     r0, [sp, #S_ERR]
    mov     r0, r4                  @ displays
    movs    r1, #0                  @ index 0
    add     r3, sp, #S_ERR
    ldr     r12, [r10, #L_ARR_GET_TYPED]
    add     r12, r10, r12
    blx     r12
    cmp     r0, #0
    beq.w   .Ldone
    ldr     r1, [sp, #S_ERR]
    cmp     r1, #0
    bne.w   .Ldone
    mov     r4, r0                  @ r4 = d0
    str     r0, [sp, #S_D0]

    @ ---- Step 3: bail if d0 already has "viewAreas" ----
    adr.w   r0, str_viewAreas
    bl      mk_str
    cmp     r0, #0
    beq.w   .Ldone
    mov     r5, r0                  @ key
    mov     r0, r4                  @ d0
    mov     r1, r5
    ldr     r12, [r10, #L_DICT_GET]
    add     r12, r10, r12
    blx     r12
    mov     r6, r0                  @ existing viewAreas
    mov     r0, r5
    ldr     r12, [r10, #L_CF_RELEASE]
    add     r12, r10, r12
    blx     r12
    cmp     r6, #0
    bne.w   .Ldone

    @ ---- Step 4: read widthPixels, heightPixels, widthPhysical, heightPhysical ----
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

    @ ---- Step 5: resolve kCFL* GOT pointers dynamically ----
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
    ldr     r0, [r0]                @ dereference CFBooleanRef global
    cmp     r0, #0
    beq.w   .Ldone
    str     r0, [sp, #S_FALSE]

    @ ---- Step 6: compute newWMm, newHMm = (mm * 100 + pct/2) / pct ----
    ldr     r1, [sp, #S_PCT]
    lsrs    r2, r1, #1              @ pct / 2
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

    @ ---- Step 6b: write hit marker BEFORE allocating/mutating d0 (so a crash inside Step 7/8 or after /info leaves the marker; unlinked on clean OOM) ----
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
    movs    r1, #10                 @ '\n'
    strb    r1, [r0], #1
    add     r1, sp, #S_BUF
    subs    r6, r0, r1              @ len

    adr.w   r0, str_hit_path
    movw    r1, #0x0241             @ Linux O_WRONLY | O_CREAT | O_TRUNC
    movw    r2, #0x01a4             @ 0644
    movs    r7, #5                  @ SYS_open
    svc     #0
    cmp     r0, #0
    blt     .Lafter_hit_write
    mov     r5, r0                  @ fd
    mov     r0, r5
    add     r1, sp, #S_BUF
    mov     r2, r6
    movs    r7, #4                  @ SYS_write
    svc     #0
    mov     r0, r5
    movs    r7, #6                  @ SYS_close
    svc     #0
.Lafter_hit_write:

    @ ---- Step 7: allocate all CF objects BEFORE mutating d0 (all-or-nothing) ----
    movs    r0, #0
    str     r0, [sp, #S_SAFE]
    str     r0, [sp, #S_VAREA]
    str     r0, [sp, #S_ADJ]

    @ safeArea = CFDictionaryCreateMutable(0, 0, kcb, vcb)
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

    @ viewArea = CFDictionaryCreateMutable(0, 0, kcb, vcb)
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

    @ adjArr = CFArrayCreateMutable(0, 0, acb)
    movs    r0, #0
    movs    r1, #0
    ldr     r2, [sp, #S_ACB]
    ldr     r12, [r10, #L_ARR_CREATE]
    add     r12, r10, r12
    blx     r12
    cmp     r0, #0
    beq.w   .Lcleanup_fail
    str     r0, [sp, #S_ADJ]

    @ viewAreas = CFArrayCreateMutable(0, 0, acb) -> r9
    movs    r0, #0
    movs    r1, #0
    ldr     r2, [sp, #S_ACB]
    ldr     r12, [r10, #L_ARR_CREATE]
    add     r12, r10, r12
    blx     r12
    cmp     r0, #0
    beq.w   .Lcleanup_fail
    mov     r9, r0                  @ r9 = viewAreas

    @ Populate safeArea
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

    @ Populate viewArea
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

    @ viewAreas.append(viewArea)
    mov     r0, r9
    mov     r1, r6
    ldr     r12, [r10, #L_ARR_APPEND]
    add     r12, r10, r12
    blx     r12

    @ Release local refs to safeArea, adjArr, viewArea (all retained by parents)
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

    @ ---- Step 8: commit scaled physical mm + viewAreas to d0 ----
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
    @ Clean OOM exit (d0 untouched): unlink the pre-written hit marker so no false hit remains
    adr.w   r0, str_hit_path
    movs    r7, #10                 @ SYS_unlink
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
    @ Execute replaced stock instruction: CFDictionarySetValue(r0=infoDict, r1="displays", r2=displays)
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

@ ---- Helpers (r10 = link_base, r8 = GOT base) ----

@ mk_str(r0 = const char *cstr) -> r0 = CFStringRef (UTF-8)
mk_str:
    push    {r4, lr}
    mov     r1, r0
    movs    r0, #0                  @ kCFAllocatorDefault
    mov.w   r2, #0x100              @ kCFStringEncodingUTF8 = 0x08000100
    movt    r2, #0x800
    ldr     r12, [r10, #L_STR_CREATE]
    add     r12, r10, r12
    blx     r12
    pop     {r4, pc}

@ dict_get_pos32(r0 = dict, r1 = const char *key) -> r0 = value in [1..10000] or 0 on error
dict_get_pos32:
    push    {r4, r5, r6, lr}
    sub     sp, sp, #8
    mov     r4, r0                  @ dict
    mov     r0, r1
    bl      mk_str
    cmp     r0, #0
    beq     .Lgp_zero
    mov     r5, r0                  @ CFString key
    movs    r0, #0
    str     r0, [sp, #0]            @ err = 0
    mov     r0, r4
    mov     r1, r5
    add     r2, sp, #0
    ldr     r12, [r10, #L_DICT_GET_I64]
    add     r12, r10, r12
    blx     r12
    mov     r4, r0                  @ lo
    mov     r6, r1                  @ hi
    mov     r0, r5
    ldr     r12, [r10, #L_CF_RELEASE]
    add     r12, r10, r12
    blx     r12
    ldr     r0, [sp, #0]            @ err
    cmp     r0, #0
    bne     .Lgp_zero
    cmp     r6, #0                  @ hi == 0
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

@ dict_set_i64(r0 = dict, r1 = const char *key, r2 = uint32 val)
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

@ dict_set_val(r0 = dict, r1 = const char *key, r2 = CFTypeRef val)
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

@ decode_got(r0 = offset in link_base of a PC-relative ldr instruction) -> r0 = *(void**)(r8 + got_off)
decode_got:
    ldr     r1, [r10, r0]
    add     r1, r10, r1             @ r1 = instruction address (even)
    ldrh    r2, [r1]                @ hw0
    lsrs    r3, r2, #11             @ check (hw0 >> 11) == 0x9 (Thumb-16 ldr rX, [pc, #imm8*4])
    cmp     r3, #9
    bne     .Ldg_t32
    and     r2, r2, #0xff
    lsls    r2, r2, #2              @ imm = imm8 * 4
    b       .Ldg_load
.Ldg_t32:
    ldrh    r2, [r1, #2]            @ hw1 of Thumb-32 ldr.w rX, [pc, #imm12]
    bfc     r2, #12, #20            @ imm12
.Ldg_load:
    adds    r1, r1, #4
    bic     r1, r1, #3              @ Align(PC, 4)
    ldr     r3, [r1, r2]            @ signed GOT offset
    ldr     r0, [r8, r3]            @ GOT slot value
    bx      lr

@ udiv32(r0 = num, r1 = den) -> r0 = num / den (no udiv instruction: safe on all ARMv7-A)
udiv32:
    cmp     r1, #0
    beq     .Lud_zero
    movs    r2, #0                  @ quotient
    movs    r3, #1                  @ bit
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

@ fmt_u32(r0 = dst, r1 = uint32 val) -> r0 = updated dst
fmt_u32:
    push    {r4, r5, r6, lr}
    sub     sp, sp, #16             @ reversed digits buffer
    mov     r4, r0                  @ dst
    mov     r5, r1                  @ val
    movs    r6, #0                  @ count
.Lfu_div:
    mov     r0, r5
    movs    r1, #10
    bl      udiv32
    movs    r2, #10
    mls     r1, r0, r2, r5          @ rem = val - q * 10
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
    .word   0                       @  0: L_RET            (si_disp+0xa, thumb)
    .word   0                       @  4: L_DICT_SET       (CFDictionarySetValue@plt)
    .word   0                       @  8: L_DICT_GET       (CFDictionaryGetValue@plt)
    .word   0                       @ 12: L_DICT_CREATE    (CFDictionaryCreateMutable@plt)
    .word   0                       @ 16: L_DICT_SET_I64   (CFDictionarySetInt64@plt)
    .word   0                       @ 20: L_DICT_GET_I64   (CFDictionaryGetInt64@plt)
    .word   0                       @ 24: L_DICT_TYPEID    (CFDictionaryGetTypeID@plt)
    .word   0                       @ 28: L_ARR_CREATE     (CFArrayCreateMutable@plt)
    .word   0                       @ 32: L_ARR_COUNT      (CFArrayGetCount@plt)
    .word   0                       @ 36: L_ARR_APPEND     (CFArrayAppendValue@plt)
    .word   0                       @ 40: L_ARR_GET_TYPED  (CFArrayGetTypedValueAtIndex@plt)
    .word   0                       @ 44: L_ARR_TYPEID     (CFArrayGetTypeID@plt)
    .word   0                       @ 48: L_CF_TYPEID      (CFGetTypeID@plt)
    .word   0                       @ 52: L_CF_RELEASE     (CFRelease@plt)
    .word   0                       @ 56: L_STR_CREATE     (CFStringCreateWithCString@plt)
    .word   0                       @ 60: L_INST_VCB       (si_top+0x0, data)
    .word   0                       @ 64: L_INST_KCB       (si_top+0x4, data)
    .word   0                       @ 68: L_INST_ACB       (si_arr+0x0, data)
    .word   0                       @ 72: L_INST_BFALSE    (snm_f+0x0, data)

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
