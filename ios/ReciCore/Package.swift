// swift-tools-version:5.9
// The learning logic of the iPhone app, without UIKit, so it builds and is tested on Linux too.
import PackageDescription

let package = Package(
    name: "ReciCore",
    platforms: [.iOS(.v17), .macOS(.v14)],
    products: [.library(name: "ReciCore", targets: ["ReciCore"])],
    targets: [
        .target(name: "CAnki", linkerSettings: [.linkedLibrary("sqlite3"), .linkedLibrary("z")]),
        // The Snowball stemmers of libstemmer_c (BSD, licenses/snowball-3.2.1.txt), only the
        // languages Stem.swift names.
        .target(name: "CSnowball"),
        .target(name: "ReciCore", dependencies: ["CAnki", "CSnowball"]),
        .testTarget(name: "ReciCoreTests", dependencies: ["ReciCore"]),
    ]
)
