# SPDX-License-Identifier: Apache-2.0

SIM=icarus

PWD=$(shell pwd)

VERILOG_SOURCES = $(PWD)/../../../../verilog/AXI4LSCTRLTestWrapper.v

TOPLEVEL := AXI4LSCTRLTestWrapper
MODULE   := test_axi4lsctrl

include $(shell cocotb-config --makefiles)/Makefile.sim

