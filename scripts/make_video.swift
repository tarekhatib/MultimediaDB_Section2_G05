// Builds 45sec_video.mp4 (1920x1080, 30 fps) from the six screen recordings of the real app.
// The whole app window is shown in every shot (scaled to fit, never cropped). Edits are only
// cuts that remove waiting time, plus one plain label strip naming the step.
// usage: swift make_landscape.swift <out.mp4> <clip1> ... <clip6>
import AVFoundation
import AppKit
import QuartzCore

let args = CommandLine.arguments
let outURL = URL(fileURLWithPath: args[1])
let clips = args[2...7].map { AVURLAsset(url: URL(fileURLWithPath: $0)) }

let W: CGFloat = 1920, H: CGFloat = 1080
let strip: CGFloat = 110                      // label strip at the bottom
let areaH = H - strip                         // the window is fitted into the area above it

struct Seg { let clip: Int; let a: Double; let b: Double }
struct Label { let t0: Double; let t1: Double; let text: String }

let segs: [Seg] = [
    Seg(clip: 1, a: 8.5, b: 10.5), Seg(clip: 1, a: 12.0, b: 16.5),                  // ingest
    Seg(clip: 2, a: 2.0, b: 3.5), Seg(clip: 2, a: 7.0, b: 11.5),                    // diagnose
    Seg(clip: 3, a: 3.5, b: 9.5), Seg(clip: 3, a: 12.0, b: 13.0),                   // poison
    Seg(clip: 3, a: 26.5, b: 30.0), Seg(clip: 3, a: 32.5, b: 36.0),
    Seg(clip: 4, a: 5.0, b: 6.5), Seg(clip: 4, a: 7.5, b: 11.8),                    // diagnose poisoned
    Seg(clip: 5, a: 2.5, b: 4.5), Seg(clip: 5, a: 9.5, b: 10.5), Seg(clip: 5, a: 12.0, b: 15.8), // restore
    Seg(clip: 6, a: 4.0, b: 5.2), Seg(clip: 6, a: 6.5, b: 11.5),                    // retrieve
]
// label per clip, shown for that clip's whole stretch
let clipText = [
    1: "1 · Ingest: import an image, YOLOv8n detects, CBIR indexes, SQLite stores",
    2: "2 · Diagnose: three signals → clean",
    3: "3b · Poison: target “dog”, reference photo selected, targeted PGD (ε = 4/255)",
    4: "2 · Diagnose the poisoned image: all three signals fire → poisoned",
    5: "3a · De-poison: bilateral filter → the detector sees a person again",
    6: "Retrieve: visual search (CBIR) ranks every version of the image first",
]

let comp = AVMutableComposition()
let track = comp.addMutableTrack(withMediaType: .video, preferredTrackID: kCMPersistentTrackID_Invalid)!
let ts: CMTimeScale = 600
var cursor = CMTime.zero
var instructions: [AVMutableVideoCompositionInstruction] = []
var labels: [Label] = []

for s in segs {
    let src = clips[s.clip - 1].tracks(withMediaType: .video)[0]
    let range = CMTimeRange(start: CMTime(seconds: s.a, preferredTimescale: ts),
                            end: CMTime(seconds: s.b, preferredTimescale: ts))
    try! track.insertTimeRange(range, of: src, at: cursor)
    let size = src.naturalSize
    let scale = min(W / size.width, areaH / size.height)
    let li = AVMutableVideoCompositionLayerInstruction(assetTrack: track)
    li.setTransform(CGAffineTransform(a: scale, b: 0, c: 0, d: scale,
                                      tx: (W - size.width * scale) / 2,
                                      ty: (areaH - size.height * scale) / 2), at: cursor)
    let ins = AVMutableVideoCompositionInstruction()
    ins.timeRange = CMTimeRange(start: cursor, duration: range.duration)
    ins.layerInstructions = [li]
    ins.backgroundColor = NSColor.black.cgColor
    instructions.append(ins)
    let t0 = CMTimeGetSeconds(cursor)
    cursor = cursor + range.duration
    let t1 = CMTimeGetSeconds(cursor)
    if let last = labels.last, last.text == clipText[s.clip]! {
        labels[labels.count - 1] = Label(t0: last.t0, t1: t1, text: last.text)
    } else {
        labels.append(Label(t0: t0, t1: t1, text: clipText[s.clip]!))
    }
}
let total = CMTimeGetSeconds(cursor)
print(String(format: "total %.2f s", total))

func textLayer(_ s: String) -> CALayer {
    let w = W - 120, h = strip
    let para = NSMutableParagraphStyle(); para.alignment = .center
    let attr = NSAttributedString(string: s, attributes: [
        .font: NSFont.systemFont(ofSize: 40, weight: .semibold), .foregroundColor: NSColor.white,
        .paragraphStyle: para])
    let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: Int(w), pixelsHigh: Int(h), bitsPerSample: 8,
                               samplesPerPixel: 4, hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB,
                               bytesPerRow: 0, bitsPerPixel: 0)!
    NSGraphicsContext.saveGraphicsState()
    NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep)
    let b = attr.boundingRect(with: NSSize(width: w, height: h), options: [.usesLineFragmentOrigin])
    attr.draw(with: NSRect(x: 0, y: (h - b.height) / 2, width: w, height: b.height), options: [.usesLineFragmentOrigin])
    NSGraphicsContext.restoreGraphicsState()
    let l = CALayer()
    l.contents = rep.cgImage
    l.frame = CGRect(x: 60, y: 0, width: w, height: h)      // bottom strip (layer origin is bottom-left)
    return l
}
func show(_ l: CALayer, _ t0: Double, _ t1: Double) {
    l.opacity = 0
    let a = CAKeyframeAnimation(keyPath: "opacity")
    a.values = [0, 1, 1, 0]
    a.keyTimes = [0, 0.001, 0.999, 1]
    a.beginTime = t0 == 0 ? AVCoreAnimationBeginTimeAtZero : t0
    a.duration = t1 - t0 + 0.04
    a.isRemovedOnCompletion = false
    l.add(a, forKey: "show")
}
let parent = CALayer(); parent.frame = CGRect(x: 0, y: 0, width: W, height: H)
let video = CALayer(); video.frame = parent.frame
parent.addSublayer(video)
for l in labels {
    let t = textLayer(l.text)
    show(t, l.t0, l.t1)
    parent.addSublayer(t)
}

let vc = AVMutableVideoComposition()
vc.renderSize = CGSize(width: W, height: H)
vc.frameDuration = CMTime(value: 1, timescale: 30)
vc.instructions = instructions
vc.animationTool = AVVideoCompositionCoreAnimationTool(postProcessingAsVideoLayer: video, in: parent)

try? FileManager.default.removeItem(at: outURL)
let ex = AVAssetExportSession(asset: comp, presetName: AVAssetExportPresetHighestQuality)!
ex.outputURL = outURL
ex.outputFileType = .mp4
ex.videoComposition = vc
let sem = DispatchSemaphore(value: 0)
ex.exportAsynchronously { sem.signal() }
sem.wait()
print("status", ex.status.rawValue)
