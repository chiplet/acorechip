
"""
Handy little debug tool to poke A-Core AXI4-Lite bus
over the JTAG debug interface.

Connects to openocd telnet port and sends openocd jtag
commands to initiate AXI4-Lite transactions in target device.
"""


import sys
import cmd
import time
import telnetlib

tapname = "acorechip.prog"

def send_command(tn, command):
    """
    Send a telnet command, return the reply as a string
    """
    #print(f"executing command: {command}")
    tn.write(command.encode('ascii')+b'\n')
    time.sleep(0.001) # load bearing sleep statement
    reply = tn.read_until(b'> ')
    #print(f"  got response: {reply}")
    reply = reply.split(b'\r\n')
    data = reply[1].decode('ascii')
    return data

def write(tn, addr, data):
    # addr
    send_command(tn, f"irscan {tapname} 1")
    send_command(tn, f"drscan {tapname} 32 0x{addr:08x}")
    # data
    send_command(tn, f"irscan {tapname} 2")
    send_command(tn, f"drscan {tapname} 32 0x{data:08x}")
    # write_en
    send_command(tn, f"irscan {tapname} 3")
    send_command(tn, f"drscan {tapname} 1 1")
    send_command(tn, f"drscan {tapname} 1 0")
    # write_resp
    send_command(tn, f"irscan {tapname} 4")
    bresp = send_command(tn, f"drscan {tapname} 2 0")
    bresp_str = [
        "OKAY",
        "EXOKAY",
        "SLVERR",
        "DECERR"
    ][int(bresp,16)]
    print(f"bresp = 0x{bresp} ({bresp_str})")
    time.sleep(0.1)


def read(tn, addr):
    # addr
    send_command(tn, f"irscan {tapname} 1")
    send_command(tn, f"drscan {tapname} 32 0x{addr:08x}")
    # read_en
    send_command(tn, f"irscan {tapname} 5")
    send_command(tn, f"drscan {tapname} 1 1")
    send_command(tn, f"drscan {tapname} 1 0")
    # read_data
    send_command(tn, f"irscan {tapname} 6")
    read_data = send_command(tn, f"drscan {tapname} 32 0")
    # read_resp
    send_command(tn, f"irscan {tapname} 7")
    rresp = send_command(tn, f"drscan {tapname} 2 0")
    rresp_str = [
        "OKAY",
        "EXOKAY",
        "SLVERR",
        "DECERR"
    ][int(rresp,16)]
    print(f"rresp = 0x{rresp} ({rresp_str})")
    return read_data

def status(tn):
    # mepc
    send_command(tn, f"irscan {tapname} 0xa")
    mepc = send_command(tn, f"drscan {tapname} 32 0xffffffff")
    print(f"mepc   = 0x{mepc}")
    # mcause
    send_command(tn, f"irscan {tapname} 0x9")
    mcause = send_command(tn, f"drscan {tapname} 4 0b1111")
    mcause_str = [
        "Instruction address misaligned	",
        "Instruction access fault",
        "Illegal instruction",
        "Breakpoint",
        "Load address misaligned",
        "Load access fault",
        "Store/AMO address misaligned",
        "Store/AMO access fault",
        "Environment call from U-mode",
        "Environment call from S-mode",
        "Reserved",
        "Environment call from M-mode",
        "Instruction page fault",
        "Load page fault",
        "Reserved",
        "Store/AMO page fault"
    ][int(mcause, 16)]
    print(f"mcause = 0x{mcause} ({mcause_str})")
    # pc
    send_command(tn, f"irscan {tapname} 0xb")
    pc = send_command(tn, f"drscan {tapname} 32 0xffffffff")
    print(f"pc     = 0x{pc}")

def disable(tn):
    # mepc
    send_command(tn, f"irscan {tapname} 0x8")
    mepc = send_command(tn, f"drscan {tapname} 1 0")
    print(f"disabled core")

def enable(tn):
    # mepc
    send_command(tn, f"irscan {tapname} 0x8")
    mepc = send_command(tn, f"drscan {tapname} 1 1")
    print(f"enabled core")


class CmdParse(cmd.Cmd):
    prompt = 'jtag_debugger % '
    commands = []
    tn = telnetlib.Telnet('localhost', 4444)
    tn.read_until(b'> ')

    # def __init__(self):
    #     # super.__init__()

    def do_disable(self, line):
        disable(self.tn)

    def do_enable(self, line):
        enable(self.tn)

    def do_status(self, line):
        status(self.tn)
    
    def help_status(self):
        print("prints the last exception cause, mepc and current pc")

    def do_read(self, line):
        try:
            addr = int(line, 0)
            read_data = read(self.tn, addr)
            print(read_data)
        except Exception as e:
            print(f"couldn't parse address '{line}': {e}")
            exit(-1)
    
    def help_read(self):
        print("read <address>")
    
    def do_exit(self, line):
        self.tn.close()
        sys.exit()

    def do_write(self, line):
        try:
            addr, data = line.split(' ')
            addr = int(addr, 0)
            data = int(data, 0)
            write(self.tn, addr, data)
        except Exception as e:
            print(f"couldn't parse address '{line}': {e}")
            exit(-1)

    def help_write(self):
        print("read <address> <data>")
    

if __name__=='__main__':
    CmdParse().cmdloop()
