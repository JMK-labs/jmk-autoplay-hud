@ jmk-autoplay-hud (AGPL-3.0, as this package; JMK's own code): the Android Auto protocol version the receiver library announces, read from a value file.
@ Placed at the end of the added segment of tools/recipes2/aa-guidance-infobank.r2 (PROCESS-FLOWS 5k / 6t "aa version"); Controller::sendVersionRequest jumps here
@ (b.w at ver+0x10, over "movs r7,#1 ; movs r6,#4" and the six stores) and this code jumps back to ver+0x24 ("mov r0,r8", then the stock send and the stock log).
@ On entry (the stock function's state): r4 = r0 = the 6-byte buffer (new[6]), r5 = 0, r8 = this; r9-r11 are the caller's and are never touched here.
@ Reads /data/local/tmp/jmk-autoplay/aa-version (the value is AutoPlay's; this code only reads): "1.6" -> 1.6, "6.1" -> 6.1, anything else, a missing or unreadable
@ file -> 1.6 (today's version). Writes the message [0,1,0,major,0,minor], leaves r1 = buffer, r2 = 6, r6 = minor, r7 = major (the stock code after it uses them),
@ logs one line (main buffer, W, tag JMKHUD): "aav read=<0|1> v=<major>.<minor>", and goes back.
@ Two link words (written by the recipe engine, word = (target | thumb) - base): ret -> ver+0x24 (Thumb), logp -> the __android_log_buf_print stub (ARM).
    .syntax unified
    .thumb
    .text
    .globl aav
    .type aav, %function
    .thumb_func
aav:
    push    {r0-r3, r12, lr}
    sub     sp, sp, #16             @ [sp] the bytes read; later the three log arguments
    movs    r3, #0                  @ read = 0 until a known value is read
    movs    r6, #6                  @ minor
    movs    r7, #1                  @ major
    push    {r3, r6, r7}            @ keep the defaults across the system calls (r7 is the call number there)
    adr     r0, path
    movs    r1, #0                  @ O_RDONLY
    movs    r7, #5                  @ open
    svc     #0
    cmp     r0, #0
    blt     .Ldefault
    mov     r12, r0                 @ fd
    add     r1, sp, #12             @ the 16 bytes below the three kept words
    movs    r2, #4
    movs    r7, #3                  @ read
    svc     #0
    mov     r2, r0                  @ n
    mov     r0, r12
    movs    r7, #6                  @ close
    push    {r2}
    svc     #0
    pop     {r2}
    cmp     r2, #3
    blt     .Ldefault
    ldrb    r0, [sp, #12]
    ldrb    r1, [sp, #13]
    ldrb    r2, [sp, #14]
    cmp     r1, #0x2e               @ '.'
    bne     .Ldefault
    cmp     r0, #0x31               @ "1.6"
    bne     .Lsix
    cmp     r2, #0x36
    bne     .Ldefault
    movs    r3, #1
    movs    r6, #6
    movs    r7, #1
    b       .Lgot
.Lsix:
    cmp     r0, #0x36               @ "6.1"
    bne     .Ldefault
    cmp     r2, #0x31
    bne     .Ldefault
    movs    r3, #1
    movs    r6, #1
    movs    r7, #6
.Lgot:
    add     sp, sp, #12             @ drop the kept defaults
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
    str     r3, [sp, #0]            @ the log: (LOG_ID_MAIN, WARN, "JMKHUD", "aav read=%d v=%d.%d", read, major, minor)
    str     r7, [sp, #4]
    str     r6, [sp, #8]
    movs    r0, #0
    movs    r1, #5
    adr     r2, tag
    adr     r3, fmt
    adr     r12, base
    push    {r0}
    ldr     r0, [r12, #4]           @ logp
    add     r12, r12, r0
    pop     {r0}
    blx     r12
    add     sp, sp, #16
    pop     {r0-r3, r12, lr}
    mov     r1, r4                  @ as the stock code leaves them before its send
    movs    r2, #6
    adr     r0, base
    ldr     r3, [r0, #0]            @ ret
    add     r3, r3, r0
    bx      r3
    .align  2
base:
    .word   0                       @ ret  (link: ver+0x24, Thumb)
    .word   0                       @ logp (link: the __android_log_buf_print stub, ARM)
path:
    .asciz  "/data/local/tmp/jmk-autoplay/aa-version"
tag:
    .asciz  "JMKHUD"
fmt:
    .asciz  "aav read=%d v=%d.%d"
    .align  2
