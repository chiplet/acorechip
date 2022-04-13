import scala.sys.process._
// OBS: sbt._ has also process. Importing scala.sys.process
// and explicitly using it ensures the correct operation

ThisBuild / scalaVersion     := "2.13.8"
ThisBuild / version          := scala.sys.process.Process("git rev-parse --short HEAD").!!.mkString.replaceAll("\\s", "")+"-SNAPSHOT"
ThisBuild / organization     := "Chisel-blocks"

val chiselVersion = "3.5.1"

lazy val root = (project in file("."))
  .settings(
    name := "acorechip",
    libraryDependencies ++= Seq(
      "edu.berkeley.cs" %% "chisel3" % chiselVersion,
      "edu.berkeley.cs" %% "chiseltest" % "0.5.1",
      "edu.berkeley.cs" %% "chisel-iotesters" % "2.5.0"
    ),
    scalacOptions ++= Seq(
      "-language:reflectiveCalls",
      "-deprecation",
      "-feature",
      "-Xcheckinit",
      "-P:chiselplugin:genBundleElements",
    ),
    addCompilerPlugin("edu.berkeley.cs" % "chisel3-plugin" % chiselVersion cross CrossVersion.full),
  )

// Parse the version of a submodle from the git submodule status
// for those modules not version controlled by Maven or equivalent
def gitSubmoduleHashSnapshotVersion(submod: String): String = {
    val shellcommand =  "git submodule status | grep %s | awk '{print substr($1,0,7)}'".format(submod)
    scala.sys.process.Process(Seq("/bin/sh", "-c", shellcommand )).!!.mkString.replaceAll("\\s", "")+"-SNAPSHOT"
}

// Put your git-version controlled snapshots here
// libraryDependencies += "Chisel-blocks" %% "someblock" % gitSubmoduleHashSnapshotVersion("someblock")
libraryDependencies += "Chisel-blocks" %% "amba" % gitSubmoduleHashSnapshotVersion("amba")
libraryDependencies += "Chisel-blocks" %% "acorebase" % gitSubmoduleHashSnapshotVersion("ACoreBase")
libraryDependencies += "Chisel-blocks" %% "progmem" % gitSubmoduleHashSnapshotVersion("ProgMem")
//libraryDependencies += "Chisel-blocks" %% "ram" % gitSubmoduleHashSnapshotVersion("RAM")
//libraryDependencies += "Chisel-blocks" %% "gpio" % gitSubmoduleHashSnapshotVersion("GPIO")
libraryDependencies += "Chisel-blocks" %% "jtag" % gitSubmoduleHashSnapshotVersion("JTAG")

