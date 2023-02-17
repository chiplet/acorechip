#!/usr/bin/python3

import itertools
import subprocess

supported_extensions = ["m", "f", "c"]

ext_strings = []
for i in range(len(supported_extensions)+1):
    for comb in itertools.combinations(supported_extensions, i):
        ext_strings.append(''.join(comb))

for ext in ext_strings:
    isa_string = "rv32i"+ext
    # Execute command
    print(f"- {isa_string}")
    output = subprocess.check_output(f"sbt 'runMain acorechip.ACoreChip -isa_string {isa_string}'", shell=True)
    print(output.decode('utf-8'))

