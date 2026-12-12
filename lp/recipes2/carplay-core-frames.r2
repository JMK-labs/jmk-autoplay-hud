jmk-so-recipe 2
# libCarPlayCore: ProcessFrames waits 10 s for a video frame, not 200 ms (a short Wi-Fi stall no longer ends the CarPlay video stream for good).
# The same change as the format 1 recipe carplay-core-frames-ef49c09b (ported from the Open-HMG wireless CarPlay + Android Auto mod, AGPL-3.0, VysseCodes:
# https://github.com/Open-HMG/hmgapi-wireless-cp-aa v2.2.0-rc.9; upstream issue #25 / pull request #26, AwsomeFox), found here by the function's symbol and the
# shape of the three instructions that load the wait (movs r7,#0 / add.w r4,r6,#0x38 / movt r7,#0xffff, then the five that pass it on), not by a file offset.
# New bytes: movs r7,#10 / movt r7,#0. Holds only hashes of the stock bytes and the new bytes written.
id carplay-core-frames
file libCarPlayCore.so
soname libCarPlayCore.so
sym frames AirPlayReceiverSessionScreen_ProcessFrames func
win wait in frames
alt wait 20 - fd7a57cf35305ce5027dfb39d26ffe78783e343c1470c8ef89fbccdff7af6262 585df44e5247d6655d0e9596ff74240149e737ceb5a04c506070e9d4654ec063
set wait+0 0a
set wait+6 c0f20007
