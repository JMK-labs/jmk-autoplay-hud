jmk-so-recipe 2
# libCarPlayCore: AirPlayReceiverSessionStart takes Wi-Fi sessions. The same change as the format 1 recipe carplay-core-wifi (stock d3a47296 -> c537d584): the transport check
# (cmp r4,#0x10 / beq.w <go on> / movw r4,#0xe5b1 / movt r4,#0xffff / b <fail>) goes on for every transport: the conditional branch becomes an unconditional one to the SAME target,
# read from the stock instruction itself. Found by the function's symbol and the shape of those five instructions, not by a file offset. A build without the check (the Korean
# Ioniq 5's ef49c09b takes Wi-Fi sessions as it is) has no such place: nothing is done there.
# Holds only hashes of the stock bytes; the new bytes are computed from the stock branch.
id carplay-core-wifi
file libCarPlayCore.so
soname libCarPlayCore.so
sym start AirPlayReceiverSessionStart func
win gate in start
alt gate 16 14:2 819fa4b6c5aa6b48c848e2ed1cdc792f0204eed55f61741235df54a864e11c0b 144eb0e4e66d95e35c89ae255439eeb72e73c8aecce03484c152652bae455ece
tgt go gate+2 cw
jump gate+2 bw go
