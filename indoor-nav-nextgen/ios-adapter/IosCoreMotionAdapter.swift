import CoreML
import CoreMotion
import Foundation

// MARK: - KMP-Aligned Data Transfer Structs (Zero Wi-Fi / Location Entitlements)

/// Gravity-aligned unit quaternion `(w, x, y, z)` mapping device body frame to `.xArbitraryZVertical`
/// world frame (`+Z_world = UP`). Never driven by magnetic heading indoors.
public struct Nav30Quaternion: Sendable {
    public let w: Double
    public let x: Double
    public let y: Double
    public let z: Double

    public init(w: Double, x: Double, y: Double, z: Double) {
        self.w = w
        self.x = x
        self.y = y
        self.z = z
    }
}

/// 100 Hz 6-axis IMU sample in SI units matching `ru.siriusbiotech.nav30.ImuSample`.
///
/// Unit contract:
/// - `timestampNs`: monotonic uptime nanoseconds (`Int64(motion.timestamp * 1e9)`).
/// - `ax, ay, az`: specific force in `m/s^2` including gravity (flat face-up stationary = `(0, 0, +9.80665)`).
///   Derived from CoreMotion via `-(gravity + userAcceleration) * 9.80665`.
/// - `wx, wy, wz`: angular velocity in `rad/s` around device `(+X right, +Y up, +Z out of screen)`.
/// - `attitude`: 6-axis `.xArbitraryZVertical` quaternion (magnetometer-free!).
public struct Nav30ImuSample: Sendable {
    public let timestampNs: Int64
    public let ax: Double
    public let ay: Double
    public let az: Double
    public let wx: Double
    public let wy: Double
    public let wz: Double
    public let attitude: Nav30Quaternion

    public init(
        timestampNs: Int64,
        ax: Double, ay: Double, az: Double,
        wx: Double, wy: Double, wz: Double,
        attitude: Nav30Quaternion
    ) {
        self.timestampNs = timestampNs
        self.ax = ax; self.ay = ay; self.az = az
        self.wx = wx; self.wy = wy; self.wz = wz
        self.attitude = attitude
    }
}

/// 50 Hz magnetometer sample in device body frame (`uT`) paired with gravity-up unit vector in body frame.
/// 100% available on iOS with zero location or Wi-Fi permissions.
public struct Nav30MagnetometerSample: Sendable {
    public let timestampNs: Int64
    public let bxUt: Double
    public let byUt: Double
    public let bzUt: Double
    public let upBodyX: Double
    public let upBodyY: Double
    public let upBodyZ: Double

    public init(
        timestampNs: Int64,
        bxUt: Double, byUt: Double, bzUt: Double,
        upBodyX: Double, upBodyY: Double, upBodyZ: Double
    ) {
        self.timestampNs = timestampNs
        self.bxUt = bxUt; self.byUt = byUt; self.bzUt = bzUt
        self.upBodyX = upBodyX; self.upBodyY = upBodyY; self.upBodyZ = upBodyZ
    }
}

/// Thermal/touch-guarded barometer sample in `hPa` (converted from Apple `CMAltitudeData.pressure` kPa * 10).
public struct Nav30BarometerSample: Sendable {
    public let timestampNs: Int64
    public let pressureHpa: Double
    public let relativeAltitudeM: Double
    public let lastTouchTimestampNs: Int64

    public init(
        timestampNs: Int64,
        pressureHpa: Double,
        relativeAltitudeM: Double,
        lastTouchTimestampNs: Int64
    ) {
        self.timestampNs = timestampNs
        self.pressureHpa = pressureHpa
        self.relativeAltitudeM = relativeAltitudeM
        self.lastTouchTimestampNs = lastTouchTimestampNs
    }
}

/// Output of an on-device `< 1 MB` CoreML RoNIN / TLIO / Tiny-TCN 1D-ResNet inertial odometry model.
public struct Nav30NeuralDeltaPrediction: Sendable {
    public let deltaX: Double
    public let deltaY: Double
    public let covXX: Double
    public let covYY: Double
    public let covXY: Double

    public init(deltaX: Double, deltaY: Double, covXX: Double, covYY: Double, covXY: Double) {
        self.deltaX = deltaX
        self.deltaY = deltaY
        self.covXX = covXX
        self.covYY = covYY
        self.covXY = covXY
    }
}

/// Snapshot of magnetic field quality captured ONLY at single-tap initialization (never used for continuous yaw).
public struct Nav30InitialCompassHint: Sendable {
    public let magneticNormUt: Double
    public let isFieldNominal: Bool
    public let magneticYawCwRad: Double?

    public init(magneticNormUt: Double, isFieldNominal: Bool, magneticYawCwRad: Double?) {
        self.magneticNormUt = magneticNormUt
        self.isFieldNominal = isFieldNominal
        self.magneticYawCwRad = magneticYawCwRad
    }
}

// MARK: - KMP Engine Sink Protocol

/// Bridge sink implemented by the exported KMP `MapConstrainedRBPF` wrapper on iOS.
///
/// Example KMP binding (when linking the `Nav30Core` Kotlin/Native XCFramework):
/// ```swift
/// final class KmpRbpfSink: Nav30EngineSink {
///     let engine: MapConstrainedRBPF
///     init(engine: MapConstrainedRBPF) { self.engine = engine }
///     func onImuSample(_ s: Nav30ImuSample) {
///         if let est = engine.updateImuRaw(
///             timestampNs: s.timestampNs,
///             ax: s.ax, ay: s.ay, az: s.az,
///             wx: s.wx, wy: s.wy, wz: s.wz,
///             qw: s.attitude.w, qx: s.attitude.x, qy: s.attitude.y, qz: s.attitude.z
///         ) { onEstimate?(est) }
///     }
///     func onMagnetometerSample(_ m: Nav30MagnetometerSample) {
///         _ = engine.updateMagnetometer(
///             timestampNs: m.timestampNs,
///             bxBodyUt: m.bxUt, byBodyUt: m.byUt, bzBodyUt: m.bzUt,
///             upBodyX: m.upBodyX, upBodyY: m.upBodyY, upBodyZ: m.upBodyZ
///         )
///     }
///     func onBarometerSample(_ b: Nav30BarometerSample) {
///         _ = engine.updateBarometer(timestampNs: b.timestampNs,
///                                    pressureHpa: b.pressureHpa,
///                                    lastTouchTimestampNs: b.lastTouchTimestampNs,
///                                    batteryTempRiseCPerMin: 0.0)
///     }
/// }
/// ```
public protocol Nav30EngineSink: AnyObject {
    func onImuSample(_ sample: Nav30ImuSample)
    func onMagnetometerSample(_ sample: Nav30MagnetometerSample)
    func onBarometerSample(_ sample: Nav30BarometerSample)
}

// MARK: - CoreML Pluggable Neural Inertial Odometry Runner (< 1 MB FP16)

/// Pluggable CoreML runner for `< 1 MB` RoNIN / TLIO / Tiny-TCN 1D-ResNet models predicting
/// gravity-aligned `(deltaX, deltaY, covXX, covYY, covXY)` from a `[1, 6, 200]` float32 IMU tensor
/// (`2.0 s @ 100 Hz`, `+X` right, `+Y` forward, `+Z` up).
///
/// Runs on Apple Neural Engine / GPU (`computeUnits = .all`, `< 1.0 ms` inference).
/// If the `.mlmodelc` asset is not bundled or prediction fails, returns `nil` so KMP's
/// `NeuralInertialOdometryBackend` seamlessly falls back to `GravityAlignedPdrWithZupt`.
public final class CoreMLInertialOdometryRunner {
    public static let defaultInputFeatureName = "imu_window"
    public static let defaultOutputDisplacementName = "displacement"
    public static let defaultOutputLogCovarianceName = "log_covariance"
    public static let expectedSampleCount = 200
    public static let expectedWindowSec = 2.0
    public static let expectedStrideSec = 0.5
    public static let logVarMin = -8.0
    public static let logVarMax = 4.0
    public static let rhoMax = 0.95

    public let modelName: String
    private let model: MLModel?
    private let inputFeatureName: String
    private let outputDeltaName: String
    private let outputCovName: String?

    public var isLoaded: Bool { model != nil }

    public init(
        compiledModelURL: URL?,
        modelName: String = "TinyTCN-NIO-FP16",
        inputFeatureName: String = CoreMLInertialOdometryRunner.defaultInputFeatureName,
        outputDeltaName: String = CoreMLInertialOdometryRunner.defaultOutputDisplacementName,
        outputCovName: String? = CoreMLInertialOdometryRunner.defaultOutputLogCovarianceName
    ) {
        self.modelName = modelName
        self.inputFeatureName = inputFeatureName
        self.outputDeltaName = outputDeltaName
        self.outputCovName = outputCovName

        guard let url = compiledModelURL else {
            self.model = nil
            return
        }
        let cfg = MLModelConfiguration()
        cfg.computeUnits = .all
        cfg.allowLowPrecisionAccumulationOnGPU = true
        self.model = try? MLModel(contentsOf: url, configuration: cfg)
    }

    /// Decodes canonical TLIO `[log_var_x, log_var_y, rho]` outputs into strictly SPD `(covXX, covYY, covXY)`.
    public static func decodeLogCovariance(
        rawLogVarX: Double,
        rawLogVarY: Double,
        rawRho: Double = 0.0
    ) -> (covXX: Double, covYY: Double, covXY: Double) {
        let covXX = rawLogVarX.isFinite ? exp(min(logVarMax, max(logVarMin, rawLogVarX))) : 0.0025
        let covYY = rawLogVarY.isFinite ? exp(min(logVarMax, max(logVarMin, rawLogVarY))) : 0.0025
        let rho = rawRho.isFinite ? min(rhoMax, max(-rhoMax, rawRho)) : 0.0
        let covXY = rho * sqrt(covXX * covYY)
        return (covXX, covYY, covXY)
    }

    /// Runs CoreML inference on a channel-first `[6 * sampleCount]` gravity-aligned IMU buffer (default `sampleCount = 200`).
    public func predict(gravityAlignedImu6xN: [Float], sampleCount: Int = CoreMLInertialOdometryRunner.expectedSampleCount) -> Nav30NeuralDeltaPrediction? {
        guard let model = model, sampleCount > 0, gravityAlignedImu6xN.count == 6 * sampleCount else {
            return nil
        }
        guard let inputArray = try? MLMultiArray(
            shape: [1, 6, NSNumber(value: sampleCount)],
            dataType: .float32
        ) else {
            return nil
        }

        let dstPtr = inputArray.dataPointer.bindMemory(to: Float.self, capacity: gravityAlignedImu6xN.count)
        gravityAlignedImu6xN.withUnsafeBufferPointer { src in
            guard let base = src.baseAddress else { return }
            dstPtr.update(from: base, count: gravityAlignedImu6xN.count)
        }

        guard let provider = try? MLDictionaryFeatureProvider(dictionary: [
            inputFeatureName: MLFeatureValue(multiArray: inputArray)
        ]),
            let out = try? model.prediction(from: provider),
            let deltaArr = out.featureValue(for: outputDeltaName)?.multiArrayValue,
            deltaArr.count >= 2
        else {
            return nil
        }

        let dx = deltaArr[0].doubleValue
        let dy = deltaArr[1].doubleValue
        guard dx.isFinite && dy.isFinite else { return nil }

        // Default heteroscedastic covariance if model outputs only [dx, dy]
        var covXX = 0.0025
        var covYY = 0.0025
        var covXY = 0.0

        if let covName = outputCovName,
           let covArr = out.featureValue(for: covName)?.multiArrayValue,
           covArr.count >= 2 {
            // Canonical TinyResNet1DTCN TLIO parameterization: [log_var_x, log_var_y, rho]
            let raw0 = covArr[0].doubleValue
            let raw1 = covArr[1].doubleValue
            let raw2 = covArr.count >= 3 ? covArr[2].doubleValue : 0.0
            let decoded = Self.decodeLogCovariance(rawLogVarX: raw0, rawLogVarY: raw1, rawRho: raw2)
            covXX = decoded.covXX
            covYY = decoded.covYY
            covXY = decoded.covXY
        } else if deltaArr.count >= 4 {
            // Single-head 5-output model fallback: [dx, dy, log_var_x, log_var_y, (optional) rho]
            let raw0 = deltaArr[2].doubleValue
            let raw1 = deltaArr[3].doubleValue
            let raw2 = deltaArr.count >= 5 ? deltaArr[4].doubleValue : 0.0
            let decoded = Self.decodeLogCovariance(rawLogVarX: raw0, rawLogVarY: raw1, rawRho: raw2)
            covXX = decoded.covXX
            covYY = decoded.covYY
            covXY = decoded.covXY
        }

        return Nav30NeuralDeltaPrediction(
            deltaX: dx,
            deltaY: dy,
            covXX: covXX,
            covYY: covYY,
            covXY: covXY
        )
    }
}

// MARK: - iOS CoreMotion Adapter (100% Wi-Fi-Free, Zero Permissions)

/// Configuration for [IosCoreMotionAdapter].
public struct Nav30CoreMotionConfig: Sendable {
    public let imuRateHz: Double
    public let magnetometerRateHz: Double
    public let enableBarometer: Bool
    public let enableMagnetometer: Bool

    public init(
        imuRateHz: Double = 100.0,
        magnetometerRateHz: Double = 50.0,
        enableBarometer: Bool = true,
        enableMagnetometer: Bool = true
    ) {
        self.imuRateHz = imuRateHz
        self.magnetometerRateHz = magnetometerRateHz
        self.enableBarometer = enableBarometer
        self.enableMagnetometer = enableMagnetometer
    }
}

/// Exact iOS platform sensor glue feeding:
/// 1. `100 Hz` 6-axis gravity-aligned IMU via `CMMotionManager` with `.xArbitraryZVertical`
///    (NEVER magnetic heading for indoor yaw!), properly converting Apple `g` units to SI `m/s^2`.
/// 2. `50 Hz` raw magnetometer (`CMMagnetometerData` in `uT`) paired with latest 6-axis gravity-up
///    vector for `MapConstrainedRBPF.updateMagnetometer(...)` — 100% available on iOS with ZERO
///    Wi-Fi/Location entitlements! (Note: under `.xArbitraryZVertical`, `CMDeviceMotion.magneticField`
///    is disabled by Apple, so dedicated `startMagnetometerUpdates` is required and RBPF's online
///    hard-iron bias KF `(magBiasV, magBiasH)` cancels raw hard-iron offsets automatically.)
/// 3. Barometer (`CMAltimeter`, converting Apple `kPa` -> `hPa` via `* 10.0`) + screen-touch
///    timestamp guard feeding `MapConstrainedRBPF.updateBarometer(...)` for escalator snaps.
public final class IosCoreMotionAdapter {
    private static let gravityMps2: Double = 9.80665

    private let config: Nav30CoreMotionConfig
    private weak var sink: Nav30EngineSink?
    private let motionManager = CMMotionManager()
    private let altimeter = CMAltimeter()
    private let sensorQueue: OperationQueue

    // State accessed exclusively on sensorQueue (except atomic touch timestamp guarded by lock)
    private let stateLock = NSLock()
    private var isRunning = false
    private var lastTouchUptimeNs: Int64 = -1
    private var latestUpBody: (Double, Double, Double) = (0.0, 0.0, 1.0)
    private var latestMagBodyUt: (Double, Double, Double)? = nil

    public init(sink: Nav30EngineSink, config: Nav30CoreMotionConfig = Nav30CoreMotionConfig()) {
        self.sink = sink
        self.config = config
        let q = OperationQueue()
        q.name = "ru.siriusbiotech.nav30.coremotion"
        q.maxConcurrentOperationCount = 1
        q.qualityOfService = .userInteractive
        self.sensorQueue = q
    }

    deinit {
        stop()
    }

    /// Call from SwiftUI / UIKit touch gesture handlers whenever the user interacts with the screen.
    /// Feeds the 3.0 s thermal/grip spike guard in `ThermalGuardedBaroEscalatorDetector`.
    public func notifyScreenTouch() {
        let nowNs = Int64(ProcessInfo.processInfo.systemUptime * 1_000_000_000.0)
        stateLock.lock()
        lastTouchUptimeNs = nowNs
        stateLock.unlock()
    }

    /// Captures a one-shot magnetic sanity snapshot for single-tap initialization ONLY.
    /// If indoor steel distorts `|B|` outside `49 +/- 15 uT`, `isFieldNominal` is `false` so
    /// `MapConstrainedRBPF` uses a 100% uniform 360-degree stratified heading ring.
    public func captureInitialCompassHint() -> Nav30InitialCompassHint {
        stateLock.lock()
        let mag = latestMagBodyUt
        stateLock.unlock()

        guard let (bx, by, bz) = mag else {
            return Nav30InitialCompassHint(magneticNormUt: 0.0, isFieldNominal: false, magneticYawCwRad: nil)
        }
        let norm = sqrt(bx * bx + by * by + bz * bz)
        let nominal = abs(norm - 49.0) < 15.0
        return Nav30InitialCompassHint(
            magneticNormUt: norm,
            isFieldNominal: nominal,
            magneticYawCwRad: nil // Intentionally never trust raw uncalibrated compass yaw on iOS indoors
        )
    }

    /// Starts 100 Hz `.xArbitraryZVertical` DeviceMotion + 50 Hz Magnetometer + CMAltimeter.
    /// Requires ZERO Wi-Fi, Bluetooth, or CoreLocation permissions!
    public func start() {
        stateLock.lock()
        if isRunning {
            stateLock.unlock()
            return
        }
        isRunning = true
        stateLock.unlock()

        // 1. 100 Hz 6-axis gravity-aligned IMU (STRICTLY .xArbitraryZVertical — NEVER magnetic yaw!)
        if motionManager.isDeviceMotionAvailable {
            motionManager.deviceMotionUpdateInterval = 1.0 / max(20.0, config.imuRateHz)
            motionManager.showsDeviceMovementDisplay = false
            motionManager.startDeviceMotionUpdates(
                using: .xArbitraryZVertical,
                to: sensorQueue
            ) { [weak self] motion, _ in
                guard let self = self, let m = motion else { return }
                self.handleDeviceMotion(m)
            }
        }

        // 2. 50 Hz Magnetometer (raw body-frame uT -> RBPF gravity projection + online hard-iron bias KF)
        if config.enableMagnetometer && motionManager.isMagnetometerAvailable {
            motionManager.magnetometerUpdateInterval = 1.0 / max(10.0, config.magnetometerRateHz)
            motionManager.startMagnetometerUpdates(to: sensorQueue) { [weak self] magData, _ in
                guard let self = self, let mag = magData else { return }
                self.handleMagnetometer(mag)
            }
        }

        // 3. Barometer (CMAltimeter: relative altitude + kPa pressure converted to hPa!)
        if config.enableBarometer && CMAltimeter.isRelativeAltitudeAvailable() {
            altimeter.startRelativeAltitudeUpdates(to: sensorQueue) { [weak self] altData, _ in
                guard let self = self, let alt = altData else { return }
                self.handleAltimeter(alt)
            }
        }
    }

    /// Stops all CoreMotion and CMAltimeter updates cleanly.
    public func stop() {
        stateLock.lock()
        if !isRunning {
            stateLock.unlock()
            return
        }
        isRunning = false
        stateLock.unlock()

        motionManager.stopDeviceMotionUpdates()
        motionManager.stopMagnetometerUpdates()
        altimeter.stopRelativeAltitudeUpdates()
        sensorQueue.cancelAllOperations()
    }

    // MARK: - Sensor Handlers (Executed Serially on sensorQueue)

    private func handleDeviceMotion(_ motion: CMDeviceMotion) {
        let tsNs = Int64(motion.timestamp * 1_000_000_000.0)

        // CoreMotion gravity + userAcceleration are in 'g' pointing downward on flat face-up (+Z up -> -1g).
        // Negate and multiply by 9.80665 to match SI specific force (+9.80665 on +Z when flat face-up).
        let g = motion.gravity
        let ua = motion.userAcceleration
        let ax = -(g.x + ua.x) * Self.gravityMps2
        let ay = -(g.y + ua.y) * Self.gravityMps2
        let az = -(g.z + ua.z) * Self.gravityMps2

        // CoreMotion rotationRate is already right-handed rad/s around (+X right, +Y up, +Z out of screen).
        let rr = motion.rotationRate
        let q = motion.attitude.quaternion

        // Store normalized upward vertical vector in body frame (-gravity) for magnetometer projection.
        let gNorm = sqrt(g.x * g.x + g.y * g.y + g.z * g.z)
        if gNorm > 1e-6 {
            stateLock.lock()
            latestUpBody = (-g.x / gNorm, -g.y / gNorm, -g.z / gNorm)
            stateLock.unlock()
        }

        let sample = Nav30ImuSample(
            timestampNs: tsNs,
            ax: ax, ay: ay, az: az,
            wx: rr.x, wy: rr.y, wz: rr.z,
            attitude: Nav30Quaternion(w: q.w, x: q.x, y: q.y, z: q.z)
        )
        sink?.onImuSample(sample)
    }

    private func handleMagnetometer(_ data: CMMagnetometerData) {
        let tsNs = Int64(data.timestamp * 1_000_000_000.0)
        let f = data.magneticField

        stateLock.lock()
        latestMagBodyUt = (f.x, f.y, f.z)
        let up = latestUpBody
        stateLock.unlock()

        let sample = Nav30MagnetometerSample(
            timestampNs: tsNs,
            bxUt: f.x, byUt: f.y, bzUt: f.z,
            upBodyX: up.0, upBodyY: up.1, upBodyZ: up.2
        )
        sink?.onMagnetometerSample(sample)
    }

    private func handleAltimeter(_ data: CMAltitudeData) {
        let tsNs = Int64(data.timestamp * 1_000_000_000.0)
        // CRITICAL Apple CoreMotion unit conversion: CMAltitudeData.pressure is in kPa -> multiply by 10 for hPa!
        let pressureHpa = data.pressure.doubleValue * 10.0
        let relAltM = data.relativeAltitude.doubleValue

        stateLock.lock()
        let touchNs = lastTouchUptimeNs
        stateLock.unlock()

        let sample = Nav30BarometerSample(
            timestampNs: tsNs,
            pressureHpa: pressureHpa,
            relativeAltitudeM: relAltM,
            lastTouchTimestampNs: touchNs
        )
        sink?.onBarometerSample(sample)
    }
}
