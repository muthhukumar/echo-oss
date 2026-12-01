// swift-tools-version:6.0
import PackageDescription

let package = Package(
    name: "Echo",
    platforms: [.macOS(.v14)],
    targets: [
        // Pure logic shared with the tests: filters, privacy policy, capture sessions, local queue,
        // Firestore REST encoding. No AppKit, no Accessibility.
        .target(
            name: "EchoCore",
            linkerSettings: [.linkedLibrary("sqlite3")]
        ),
        .executableTarget(
            name: "Echo",
            dependencies: ["EchoCore"],
            path: "Sources/EchoMac",
            linkerSettings: [
                .linkedFramework("ApplicationServices"),
                .linkedFramework("Carbon"),
                .linkedFramework("ServiceManagement"),
                .linkedFramework("AuthenticationServices"),
                .linkedFramework("Security"),
            ]
        ),
        .testTarget(name: "EchoCoreTests", dependencies: ["EchoCore"]),
    ]
)
