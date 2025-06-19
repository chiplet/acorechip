#!/usr/bin/python3

import itertools
import subprocess
import os

supported_extensions = ["m"]

ext_strings = []
for i in range(len(supported_extensions)+1):
    for comb in itertools.combinations(supported_extensions, i):
        ext_strings.append(''.join(comb))

acc_default_path = os.path.join(os.path.dirname(os.path.realpath(__file__)), "acorechip-default.yml")
jtag_default_path = os.path.join(os.path.dirname(os.path.realpath(__file__)), "jtag-default.yml")

multicore_acc_path = os.path.join(os.path.dirname(os.path.realpath(__file__)), "acorechip-multicore-default.yml")
multicore_jtag_path = os.path.join(os.path.dirname(os.path.realpath(__file__)), "jtag-multicore-default.yml")

for ext in ext_strings:
    isa_string = "rv32i"+ext
    # Test single-core build
    print(f"- {isa_string}")
    output = subprocess.check_output(
        f"./configure && make ACoreChip isa_string={isa_string} acorechip_config={acc_default_path} jtag_config={jtag_default_path}",
        shell=True
    )
    print(output.decode('utf-8'))
    # Test multi-core build
    print(f"- {isa_string} (multicore)")
    output = subprocess.check_output(
        f"./configure && make ACoreChip isa_string={isa_string} acorechip_config={multicore_acc_path} jtag_config={multicore_jtag_path}",
        shell=True
    )
    print(output.decode('utf-8'))
