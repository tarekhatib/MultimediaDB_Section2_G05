// Builds 45sec_video.mp4 (1080x1920, 30 fps) from the six screen recordings of the real app.
// Only cuts, crops and captions: no frame is altered, sped up or generated.
// usage: swift make_short.swift <out.mp4> <clip1> ... <clip6>
import AVFoundation
import AppKit
import QuartzCore

let args = CommandLine.arguments
let outURL = URL(fileURLWithPath: args[1])
let clips = args[2...7].map { AVURLAsset(url: URL(fileURLWithPath: $0)) }

let W: CGFloat = 1080, H: CGFloat = 1920
let panelY: CGFloat = 300, panelH: CGFloat = 1320       // footage panel (top-left coordinates)

struct Seg { let clip: Int; let a: Double; let b: Double; let x0: CGFloat }
struct Cap { let t0: Double; let t1: Double; let top: String; let bottom: String }

// (clip index 1-based, source in/out seconds, crop left edge in source pixels)
let segs: [Seg] = [
    Seg(clip: 3, a: 30.0, b: 32.5, x0: 100),   // hook: clean vs poisoned
    Seg(clip: 1, a: 8.5, b: 10.5, x0: 360),    // ingest: pick zidane.jpg
    Seg(clip: 1, a: 12.0, b: 15.5, x0: 717),   // ingest: detections
    Seg(clip: 2, a: 2.0, b: 3.5, x0: 420),     // diagnose: run
    Seg(clip: 2, a: 7.0, b: 10.5, x0: 420),    // diagnose: clean
    Seg(clip: 3, a: 3.5, b: 10.0, x0: 150),    // poison: target dog, references
    Seg(clip: 3, a: 12.0, b: 13.0, x0: 350),   // poison: running
    Seg(clip: 3, a: 26.5, b: 29.5, x0: 100),   // poison: succeeded
    Seg(clip: 3, a: 32.5, b: 35.0, x0: 40),    // poison: metrics
    Seg(clip: 4, a: 5.0, b: 6.5, x0: 350),     // catch: run
    Seg(clip: 4, a: 7.5, b: 11.0, x0: 420),    // catch: poisoned
    Seg(clip: 5, a: 2.5, b: 4.5, x0: 300),     // restore: bilateral d9
    Seg(clip: 5, a: 9.5, b: 10.5, x0: 150),    // restore: recovered
    Seg(clip: 5, a: 12.0, b: 15.0, x0: 90),    // restore: before / after
    Seg(clip: 6, a: 4.0, b: 5.2, x0: 40),      // retrieve: query
    Seg(clip: 6, a: 6.5, b: 10.5, x0: 40),     // retrieve: results
    Seg(clip: 1, a: 36.0, b: 38.5, x0: 717),   // under the end card
]

let caps: [Cap] = [
    Cap(t0: 0.0, t1: 2.5, top: "These two look the same.", bottom: "The AI disagrees."),
    Cap(t0: 2.5, t1: 8.0, top: "1 · INGEST", bottom: "YOLOv8n detects · CBIR indexes · SQLite stores"),
    Cap(t0: 8.0, t1: 13.0, top: "2 · DIAGNOSE", bottom: "3 signals → CLEAN"),
    Cap(t0: 13.0, t1: 20.5, top: "3 · POISON", bottom: "target “dog”, guided by a reference photo"),
    Cap(t0: 20.5, t1: 26.0, top: "Noise ≤ 4/255 · PSNR 40.3 dB", bottom: "the AI now sees a DOG (0.99)"),
    Cap(t0: 26.0, t1: 31.0, top: "CAUGHT", bottom: "all 3 signals fire → POISONED"),
    Cap(t0: 31.0, t1: 37.0, top: "4 · DE-POISON", bottom: "bilateral filter → PERSON again (0.83)"),
    Cap(t0: 37.0, t1: 42.2, top: "5 · RETRIEVE", bottom: "CBIR finds every version"),
]
let endCard = (t0: 42.2, lines: ["MDIB", "MDIP · Section 2 · Group 05",
                                  "YOLOv8n · PGD · OpenCV · SQLite · JavaFX",
                                  "Real app · real results · no mockups"])

let comp = AVMutableComposition()
let track = comp.addMutableTrack(withMediaType: .video, preferredTrackID: kCMPersistentTrackID_Invalid)!
let ts: CMTimeScale = 600
var cursor = CMTime.zero
var instructions: [AVMutableVideoCompositionInstruction] = []

for s in segs {
    let asset = clips[s.clip - 1]
    let src = asset.tracks(withMediaType: .video)[0]
    let range = CMTimeRange(start: CMTime(seconds: s.a, preferredTimescale: ts),
                            end: CMTime(seconds: s.b, preferredTimescale: ts))
    try! track.insertTimeRange(range, of: src, at: cursor)
    let size = src.naturalSize
    let cropH = size.height
    let cropW = cropH * (W / panelH)
    let x0 = max(0, min(s.x0, size.width - cropW))
    let scale = panelH / cropH
    let li = AVMutableVideoCompositionLayerInstruction(assetTrack: track)
    li.setCropRectangle(CGRect(x: x0, y: 0, width: cropW, height: cropH), at: cursor)
    li.setTransform(CGAffineTransform(a: scale, b: 0, c: 0, d: scale,
                                      tx: (W - cropW * scale) / 2 - x0 * scale, ty: panelY), at: cursor)
    let ins = AVMutableVideoCompositionInstruction()
    ins.timeRange = CMTimeRange(start: cursor, duration: range.duration)
    ins.layerInstructions = [li]
    ins.backgroundColor = NSColor(calibratedRed: 0.06, green: 0.06, blue: 0.07, alpha: 1).cgColor
    instructions.append(ins)
    cursor = cursor + range.duration
}
let total = CMTimeGetSeconds(cursor)
print(String(format: "total %.2f s", total))

// ---- captions (Core Animation; layer coordinates have the origin bottom-left)
func textLayer(_ s: String, size: CGFloat, weight: NSFont.Weight, color: NSColor, y: CGFloat, h: CGFloat) -> CALayer {
    let w = W - 100
    let para = NSMutableParagraphStyle(); para.alignment = .center
    let attr = NSAttributedString(string: s, attributes: [
        .font: NSFont.systemFont(ofSize: size, weight: weight), .foregroundColor: color, .paragraphStyle: para])
    let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: Int(w), pixelsHigh: Int(h), bitsPerSample: 8,
                               samplesPerPixel: 4, hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB,
                               bytesPerRow: 0, bitsPerPixel: 0)!
    NSGraphicsContext.saveGraphicsState()
    NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep)
    let bound = attr.boundingRect(with: NSSize(width: w, height: h), options: [.usesLineFragmentOrigin])
    attr.draw(with: NSRect(x: 0, y: (h - bound.height) / 2, width: w, height: bound.height), options: [.usesLineFragmentOrigin])
    NSGraphicsContext.restoreGraphicsState()
    let l = CALayer()
    l.contents = rep.cgImage
    l.frame = CGRect(x: 50, y: H - y - h, width: w, height: h)
    return l
}
func show(_ l: CALayer, _ t0: Double, _ t1: Double) {
    l.opacity = 0
    let a = CAKeyframeAnimation(keyPath: "opacity")
    a.values = [0, 1, 1, 0]
    a.keyTimes = [0, 0.001, 0.999, 1]
    a.beginTime = t0 == 0 ? AVCoreAnimationBeginTimeAtZero : t0
    a.duration = t1 - t0
    a.isRemovedOnCompletion = false
    l.add(a, forKey: "show")
}
let parent = CALayer(); parent.frame = CGRect(x: 0, y: 0, width: W, height: H)
let video = CALayer(); video.frame = parent.frame
parent.addSublayer(video)
let accent = NSColor(calibratedRed: 1.0, green: 0.55, blue: 0.15, alpha: 1)
for c in caps {
    let top = textLayer(c.top, size: 76, weight: .heavy, color: accent, y: 95, h: 190)
    let bottom = textLayer(c.bottom, size: 54, weight: .semibold, color: .white, y: panelY + panelH + 40, h: 220)
    show(top, c.t0, c.t1); show(bottom, c.t0, c.t1)
    parent.addSublayer(top); parent.addSublayer(bottom)
}
let card = CALayer(); card.frame = parent.frame
card.backgroundColor = NSColor(calibratedRed: 0.06, green: 0.06, blue: 0.07, alpha: 0.94).cgColor
let sizes: [CGFloat] = [150, 58, 46, 46]
let ys: [CGFloat] = [640, 830, 1000, 1080]
for (i, s) in endCard.lines.enumerated() {
    card.addSublayer(textLayer(s, size: sizes[i], weight: i == 0 ? .black : .semibold,
                               color: i == 0 ? accent : .white, y: ys[i], h: sizes[i] * 1.6))
}
show(card, endCard.t0, total + 1)
parent.addSublayer(card)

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
print("status", ex.status.rawValue, ex.error?.localizedDescription ?? "ok")
