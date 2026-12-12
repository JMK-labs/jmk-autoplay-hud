jmk-so-recipe 2
# libiap2session: the CarPlay lane message (0x5204) gets through and arrives raw. The same three changes as the format 1 recipe carplay-lanes-iap2
# (PROCESS-FLOWS 6k), each found by an exported symbol and the shape around it, not by a file offset:
#   row      the row of the handler table whose name is "LaneGuidanceInformation" and whose handler is the lane function answers 0x5204
#            (stock: 0x5202, a copy of the maneuver row above it)
#   group    in the lane function, the group callback handed to the parser is NULL (stock: add r0,pc = the lane GetPointer, whose answer for
#            parameter 2 is a data slot, not a group handler); new bytes: movs r0,#0
#   params   the four parameters of the lane list are raw blobs (type 0x0b; stock: two of one type, a group, a string)
# Holds only hashes of the stock bytes and the new bytes written.
id carplay-lanes-iap2
file libiap2session.so
soname libiap2session.so
sym table iAP2CtlHandleMsgFuncList object
sym lane iAP2ControlLaneGuidanceInformation func
sym list iAP2LaneGuidanceInformationList object size 96
win row in table
alt row 24 0:4,8:4,16:4 645a686e8571af520245f413a5a0ebeee3ae19f799d2767afa9b395383f98c23 eec8e7cc28370cbc6fa99fb634347004b87738c447c71f283da7a71f32cc997b
ptr row+0 str LaneGuidanceInformation
ptr row+16 sym iAP2ControlLaneGuidanceInformation
set row+4 04
win group in lane
alt group 36 32:4 b7d6fd689adb77468b5c87dd5ec31d4fd45f74e1b7da03fe9656fd2c74809df1 08ead94fc34b5ca2cde007d46dd0ab3af6f07cfdd9a91c03b69042f42b33784c
ref group+0x20 bl sym iAP2SessionPacketParseParamListNew
set group+4 0020
win params in list
alt params 96 68:4 23b813bc9595f484e02263ab535d34cd5c1cebf106621d36fd844139fc799223 0021e5ff6114cb615346e5b146a1809a971c24e515dcf3b4672ef60d3b977321
set params+4 0b
set params+28 0b
set params+52 0b
set params+76 0b
