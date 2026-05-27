# Usage
`jtag_debugger.py` is a simple interactive shell that can be used to interact with an acorechip implementation.

## Setup

`jtag_debugger` communicates with an OpenOCD server over telnet to control JTAG debug logic inside the DUT.

The setup is roughly as shown below:
```
DUT <-> Debug adapter (Glasgow Interface Explorer) <-> OpenOCD <-> jtag_debugger.py
```

The openocd config file contains information about the ip address and ports of the debug adapter, and jtag scan chain
configuration of the DUT and needs to be updated to match the setup in use. Following example are provided:
- `zcu104.cfg` -- using zcu104_debug_adapter as the remote_bitbang server
- `glasgow.cfg` -- using glasgow interface explorer `glasgow-openocd` applet as the remote_bitbang server.

Steps to open up a connection:
1. Set up the FPGA platform with some debug adapter that opens a remote_bitbang server.
2. Connect to the remote bitbang server using OpenOCD. OpenOCD starts a telnet server on port 4444.
   `openocd -f openocd/zcu104.cfg`
3. Start `jtag_debugger.py`. This starts an interactive promt and sends openocd commands to control the JTAG state
   machine over telnet.

## Supported Operations

**Writing to memory**
`write <address> <value>`

**Writing from memory**
`read <address>`

**Enable / Disable Core**
- `enable`
- `disable`