#!/bin/bash

CHISELDIR=$PWD
cd $CHISELDIR/amba && git pull && cd $CHISELDIR && git add $CHISELDIR
cd $CHISELDIR/ACoreBase/amba && git pull && cd $CHISELDIR/ACoreBase && git add amba && git commit -m "Update amba" && git push
cd $CHISELDIR && git add ACoreBase && git commit -m "Update amba" && git push

