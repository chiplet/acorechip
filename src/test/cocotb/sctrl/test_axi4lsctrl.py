# SPDX-License-Identifier: Apache-2.0

# pip install cocotb
import cocotb
from cocotb.clock import Clock
from cocotb.triggers import ClockCycles, with_timeout
# pip install cocotbext-axi
from cocotbext.axi import AxiLiteMaster, AxiLiteBus
from numpy import byte
import random

memory_map = {
    "core_en_reg": 0x0000_0000,  # Address for input enable register
}

@cocotb.test()
async def debug_signals(dut):
    """Debug signal names"""
    print("All signals in DUT:", [name for name in dir(dut) if not name.startswith('_')])

@cocotb.test()
async def test_axi4lsctrl(dut):
    """Basic read/write test for system controller register"""
    
    # Setup clock and reset
    clock = dut.axi4l_io_aclk
    reset = dut.axi4l_io_aresetn
    cocotb.start_soon(Clock(clock, 10, units="ns").start())
    
    # Initialize AXI-Lite Master
    axil_master = AxiLiteMaster(
        AxiLiteBus.from_prefix(dut, "axi4l_io"),
        clock,
        reset,
        reset_active_level=False
    )
    
    # Reset sequence
    reset.value = 0
    await ClockCycles(clock, 2)
    reset.value = 1
    await ClockCycles(clock, 2)

    # Test 1: Basic register write/read
    test_value = random.randint(0, 0xFFFF_FFFF)

    # Initial read operation
    in_read_op = axil_master.read(memory_map["core_en_reg"], 4)
    in_read_result = await with_timeout(in_read_op, 100, timeout_unit='ns')
    
    # Write operation
    write_op = axil_master.write(memory_map["core_en_reg"], test_value.to_bytes(4, 'little'))
    await with_timeout(write_op, 100, timeout_unit='ns')

    # Read operation
    read_op = axil_master.read(memory_map["core_en_reg"], 4)
    read_result = await with_timeout(read_op, 100, timeout_unit='ns')
    
    # Verify read data
    read_value = int.from_bytes(read_result.data, 'little')
    assert read_value == test_value, \
        f"Read back 0x{read_value:08x}, expected 0x{test_value:08x}"

    # Verify the output register propagated the value
    await ClockCycles(clock, 2)
    assert dut.io_out_en.value.integer == test_value, \
        f"Output register has 0x{dut.io_out_en.value.integer:08x}, expected 0x{test_value:08x}"

@cocotb.test()
async def test_axi4lsctrl_bit_ops(dut):
    """Test bit-level operations on system controller register"""
    
    # Setup
    clock = dut.axi4l_io_aclk
    reset = dut.axi4l_io_aresetn
    cocotb.start_soon(Clock(clock, 10, units="ns").start())
    axil_master = AxiLiteMaster(AxiLiteBus.from_prefix(dut, "axi4l_io"), clock, reset, False)
    
    # Reset
    reset.value = 0
    await ClockCycles(clock, 2)
    reset.value = 1
    await ClockCycles(clock, 2)
    
    # Test individual bit manipulation
    for bit in range(32):
        test_value = 1 << bit
        await axil_master.write(memory_map["core_en_reg"], test_value.to_bytes(4, 'little'))
        await ClockCycles(clock, 2)
        
        # Verify only the target bit is set in output
        assert dut.io_out_en.value.integer == test_value
        assert (dut.io_out_en.value.integer & (1 << bit)) != 0
        
        # Clear the bit
        await axil_master.write(memory_map["core_en_reg"], b'\x00\x00\x00\x00')
        await ClockCycles(clock, 2)
        assert dut.io_out_en.value.integer == 0



