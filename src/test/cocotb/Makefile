# SPDX-License-Identifier: Apache-2.0

SIM=icarus

PWD=$(shell pwd)

VERILOG_SOURCES = $(PWD)/../../../verilog/ACoreChip.v

TOPLEVEL := ACoreChip
MODULE   := test_pipeline
PLUSARGS := +elf=$(ELF_FILE)

include $(shell cocotb-config --makefiles)/Makefile.sim
