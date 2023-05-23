# SPDX-License-Identifier: Apache-2.0

set MODULE LSU_AXI4L

gtkwave::addCommentTracesFromList [list "System Clock and Reset"]
set core_clk_reset [list]
  lappend core_clk_reset $MODULE.io_ACLK
  # lappend core_clk_reset $MODULE.reset
  lappend core_clk_reset $MODULE.io_ARESETn
gtkwave::addSignalsFromList $core_clk_reset
gtkwave::highlightSignalsFromList $core_clk_reset
gtkwave::/Edit/Color_Format/Yellow

gtkwave::/Edit/Insert_Blank

gtkwave::addCommentTracesFromList [list "Core Interface"]
set core_iface [list]
  lappend core_iface $MODULE.io_req
  lappend core_iface $MODULE.io_gnt
  lappend core_iface $MODULE.io_req_info_ren
  lappend core_iface $MODULE.io_req_info_wen
  lappend core_iface $MODULE.io_req_info_op_width
  lappend core_iface $MODULE.io_req_info_op_unsigned
  lappend core_iface $MODULE.io_req_info_addr
  lappend core_iface $MODULE.io_req_info_wdata
  lappend core_iface $MODULE.io_rdata_ready
  lappend core_iface $MODULE.io_rdata_valid
  lappend core_iface $MODULE.io_rdata_bits
  lappend core_iface $MODULE.io_fault
gtkwave::addSignalsFromList $core_iface
gtkwave::highlightSignalsFromList $core_iface
gtkwave::/Edit/Color_Format/Orange

gtkwave::/Edit/Insert_Blank


gtkwave::addCommentTracesFromList [list "AXI4-Lite Interface"]

gtkwave::/Edit/Insert_Blank

gtkwave::addCommentTracesFromList [list "Read Address Channel"]
set axi4l_read_address [list]
  lappend axi4l_read_address $MODULE.axi4lio_AR_ready
  lappend axi4l_read_address $MODULE.axi4lio_AR_valid
  lappend axi4l_read_address $MODULE.axi4lio_AR_bits_ADDR
  lappend axi4l_read_address $MODULE.axi4lio_AR_bits_PROT
gtkwave::addSignalsFromList $axi4l_read_address
gtkwave::highlightSignalsFromList $axi4l_read_address
gtkwave::/Edit/Color_Format/Red

gtkwave::/Edit/Insert_Blank

gtkwave::addCommentTracesFromList [list "Read Data Channel"]
set axi4l_read_data [list]
  lappend axi4l_read_data $MODULE.axi4lio_R_ready
  lappend axi4l_read_data $MODULE.axi4lio_R_valid
  lappend axi4l_read_data $MODULE.axi4lio_R_bits_DATA
  lappend axi4l_read_data $MODULE.axi4lio_R_bits_RESP
gtkwave::addSignalsFromList $axi4l_read_data
gtkwave::highlightSignalsFromList $axi4l_read_data
gtkwave::/Edit/Color_Format/Red

gtkwave::/Edit/Insert_Blank

gtkwave::addCommentTracesFromList [list "Write Address Channel"]
set axi4l_write_address [list]
  lappend axi4l_write_address $MODULE.axi4lio_AW_ready
  lappend axi4l_write_address $MODULE.axi4lio_AW_valid
  lappend axi4l_write_address $MODULE.axi4lio_AW_bits_ADDR
  lappend axi4l_write_address $MODULE.axi4lio_AW_bits_PROT
gtkwave::addSignalsFromList $axi4l_write_address
gtkwave::highlightSignalsFromList $axi4l_write_address
gtkwave::/Edit/Color_Format/Violet

gtkwave::/Edit/Insert_Blank

gtkwave::addCommentTracesFromList [list "Write Data Channel"]
set axi4l_write_data [list]
  lappend axi4l_write_data $MODULE.axi4lio_W_ready
  lappend axi4l_write_data $MODULE.axi4lio_W_valid
  lappend axi4l_write_data $MODULE.axi4lio_W_bits_DATA
  lappend axi4l_write_data $MODULE.axi4lio_W_bits_STRB
gtkwave::addSignalsFromList $axi4l_write_data
gtkwave::highlightSignalsFromList $axi4l_write_data
gtkwave::/Edit/Color_Format/Violet

gtkwave::/Edit/Insert_Blank

gtkwave::addCommentTracesFromList [list "Write Response Channel"]
set axi4l_write_response [list]
  lappend axi4l_write_response $MODULE.axi4lio_B_ready
  lappend axi4l_write_response $MODULE.axi4lio_B_valid
  lappend axi4l_write_response $MODULE.axi4lio_B_bits_RESP
gtkwave::addSignalsFromList $axi4l_write_response
gtkwave::highlightSignalsFromList $axi4l_write_response
gtkwave::/Edit/Color_Format/Violet


gtkwave::/Edit/Insert_Blank

gtkwave::/Edit/UnHighlight_All
gtkwave::/Time/Zoom/Zoom_Full
gtkwave::/View/Fullscreen
