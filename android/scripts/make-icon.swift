// Renders the Android adaptive icon layers from the same drawing as the iOS icon
// (../scripts/make-icon.swift): a full-bleed gradient background and the gauge, wave and ruler
// scaled into the 66 dp safe zone of the 108 dp foreground.
//   swift android/scripts/make-icon.swift android/app/src/main/res/drawable-nodpi
import AppKit
import CoreGraphics

let outputDir = CommandLine.arguments.dropFirst().first ?? "."
let size = 432 // 108 dp at xxxhdpi
let space = CGColorSpace(name: CGColorSpace.sRGB)!
let s = CGFloat(size)

func makeContext() -> CGContext {
    CGContext(data: nil, width: size, height: size, bitsPerComponent: 8, bytesPerRow: 0, space: space,
              bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
}

func write(_ ctx: CGContext, _ name: String) {
    let rep = NSBitmapImageRep(cgImage: ctx.makeImage()!)
    let url = URL(fileURLWithPath: outputDir).appendingPathComponent(name)
    try! rep.representation(using: .png, properties: [:])!.write(to: url)
    print("wrote \(url.path)")
}

// Background: indigo to warm orange.
let bg = makeContext()
let gradient = CGGradient(colorsSpace: space, colors: [
    CGColor(red: 0.13, green: 0.14, blue: 0.40, alpha: 1),
    CGColor(red: 0.42, green: 0.20, blue: 0.55, alpha: 1),
    CGColor(red: 1.00, green: 0.56, blue: 0.18, alpha: 1),
] as CFArray, locations: [0, 0.55, 1])!
bg.drawLinearGradient(gradient, start: CGPoint(x: 0, y: s), end: CGPoint(x: s, y: 0), options: [])
write(bg, "ic_launcher_background.png")

// Foreground: the iOS glyphs (drawn in a unit square of side u), scaled and centred.
let fg = makeContext()
let u: CGFloat = 1024
// Glyph bounds in the iOS drawing: x 0.13...0.87, y 0.15...0.80 of the square.
let box = CGRect(x: 0.13 * u, y: 0.15 * u, width: 0.74 * u, height: 0.65 * u)
let scale = s * 0.6 / hypot(box.width, box.height) * 1.02
fg.translateBy(x: s / 2, y: s / 2)
fg.scaleBy(x: scale, y: scale)
fg.translateBy(x: -box.midX, y: -box.midY)

let centre = CGPoint(x: u / 2, y: u * 0.44)
let radius = u * 0.34
fg.setLineCap(.round)
fg.setStrokeColor(CGColor(red: 1, green: 1, blue: 1, alpha: 0.95))
fg.setLineWidth(u * 0.028)
fg.addArc(center: centre, radius: radius, startAngle: 0, endAngle: .pi, clockwise: false)
fg.strokePath()
for i in 0...10 {
    let a = CGFloat(i) / 10 * .pi
    let long = i % 5 == 0
    let inner = radius - (long ? u * 0.09 : u * 0.055)
    fg.setLineWidth(long ? u * 0.022 : u * 0.014)
    fg.move(to: CGPoint(x: centre.x + cos(a) * inner, y: centre.y + sin(a) * inner))
    fg.addLine(to: CGPoint(x: centre.x + cos(a) * (radius - u * 0.015), y: centre.y + sin(a) * (radius - u * 0.015)))
    fg.strokePath()
}
fg.setStrokeColor(CGColor(red: 1.0, green: 0.85, blue: 0.35, alpha: 1))
fg.setLineWidth(u * 0.03)
let left = u * 0.14, right = u * 0.86
for i in 0...200 {
    let t = CGFloat(i) / 200
    let x = left + (right - left) * t
    let y = centre.y + u * 0.16 + sin(t * 2 * .pi * 1.5) * u * 0.07
    if i == 0 { fg.move(to: CGPoint(x: x, y: y)) } else { fg.addLine(to: CGPoint(x: x, y: y)) }
}
fg.strokePath()
let needleAngle: CGFloat = .pi * 0.68
fg.setStrokeColor(CGColor(red: 1, green: 0.42, blue: 0.25, alpha: 1))
fg.setLineWidth(u * 0.03)
fg.move(to: centre)
fg.addLine(to: CGPoint(x: centre.x + cos(needleAngle) * radius * 0.86, y: centre.y + sin(needleAngle) * radius * 0.86))
fg.strokePath()
fg.setFillColor(CGColor(red: 1, green: 1, blue: 1, alpha: 1))
fg.fillEllipse(in: CGRect(x: centre.x - u * 0.04, y: centre.y - u * 0.04, width: u * 0.08, height: u * 0.08))
let rulerY = u * 0.2
fg.setFillColor(CGColor(red: 1, green: 1, blue: 1, alpha: 0.92))
fg.fill(CGRect(x: u * 0.16, y: rulerY - u * 0.05, width: u * 0.68, height: u * 0.1))
fg.setStrokeColor(CGColor(red: 0.13, green: 0.14, blue: 0.40, alpha: 1))
for i in 0...16 {
    let x = u * 0.18 + CGFloat(i) * (u * 0.64 / 16)
    fg.setLineWidth(u * 0.008)
    fg.move(to: CGPoint(x: x, y: rulerY + u * 0.05))
    fg.addLine(to: CGPoint(x: x, y: rulerY + u * (i % 4 == 0 ? -0.0 : 0.02)))
    fg.strokePath()
}
write(fg, "ic_launcher_foreground.png")
