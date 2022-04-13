#!/usr/bin/env bash
#Init submodules in this dir, if any
DIR="$( cd "$( dirname $0 )" && pwd )"
git submodule update --init

#Publish local the ones you need
#cd $DIR/clkdiv_n_2_4_8
#sbt publishLocal

#Selectively, init submodules of a larger projects
#cd $DIR/rocket-chip
#git submodule update --init chisel3
#git submodule update --init firrtl
#git submodule update --init hardfloat

#Recursively update submodeles
#cd $DIR/eagle_serdes
#git submodule update --init --recursive serdes_top
#sbt publishLocal
#Assemble executables
###sbt publishing
#cd $DIR/rocket-chip/firrtl
#sbt publishLocal
#sbt assembly

# Recursively init submodules
# a_core_base_chisel must be first as it also builds a_core_common
# FIXME: Port GPIO to AXI4-Lite and add it here
SUBMODULES="\
    ACoreBase \
    ProgMem \
    JTAG \
    amba \
    "
for module in $SUBMODULES; do
    cd ${DIR}/${module}
    if [ -f "./init_submodules.sh" ]; then
        ./init_submodules.sh
    fi
    sbt publishLocal
    cd ${DIR}
done


exit 0
