// Renders the app icon: swift scripts/make-icon.swift PhysicsToolbox/Assets.xcassets/AppIcon.appiconset/icon-1024.png
import AppKit
import CoreGraphics

let size = 1024
let output = CommandLine.arguments.dropFirst().first ?? "icon-1024.png"
let space = CGColorSpace(name: CGColorSpace.sRGB)!
guard let ctx = CGContext(data: nil, width: size, height: size, bitsPerComponent: 8, bytesPerRow: 0, space: space,
                          bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { fatalError("no context") }
let s = CGFloat(size)

// Background: indigo to warm orange.
let gradient = CGGradient(colorsSpace: space, colors: [
    CGColor(red: 0.13, green: 0.14, blue: 0.40, alpha: 1),
    CGColor(red: 0.42, green: 0.20, blue: 0.55, alpha: 1),
    CGColor(red: 1.00, green: 0.56, blue: 0.18, alpha: 1),
] as CFArray, locations: [0, 0.55, 1])!
ctx.drawLinearGradient(gradient, start: CGPoint(x: 0, y: s), end: CGPoint(x: s, y: 0), options: [])

let centre = CGPoint(x: s / 2, y: s * 0.44)
let radius = s * 0.34
ctx.setLineCap(.round)

// Gauge arc with ticks (180°).
ctx.setStrokeColor(CGColor(red: 1, green: 1, blue: 1, alpha: 0.95))
ctx.setLineWidth(s * 0.028)
ctx.addArc(center: centre, radius: radius, startAngle: 0, endAngle: .pi, clockwise: false)
ctx.strokePath()
for i in 0...10 {
    let a = CGFloat(i) / 10 * .pi
    let long = i % 5 == 0
    let inner = radius - (long ? s * 0.09 : s * 0.055)
    ctx.setLineWidth(long ? s * 0.022 : s * 0.014)
    ctx.move(to: CGPoint(x: centre.x + cos(a) * inner, y: centre.y + sin(a) * inner))
    ctx.addLine(to: CGPoint(x: centre.x + cos(a) * (radius - s * 0.015), y: centre.y + sin(a) * (radius - s * 0.015)))
    ctx.strokePath()
}

// Sine wave across the gauge.
ctx.setStrokeColor(CGColor(red: 1.0, green: 0.85, blue: 0.35, alpha: 1))
ctx.setLineWidth(s * 0.03)
let left = s * 0.14, right = s * 0.86
for i in 0...200 {
    let t = CGFloat(i) / 200
    let x = left + (right - left) * t
    let y = centre.y + s * 0.16 + sin(t * 2 * .pi * 1.5) * s * 0.07
    if i == 0 { ctx.move(to: CGPoint(x: x, y: y)) } else { ctx.addLine(to: CGPoint(x: x, y: y)) }
}
ctx.strokePath()

// Needle.
let needleAngle: CGFloat = .pi * 0.68
ctx.setStrokeColor(CGColor(red: 1, green: 0.42, blue: 0.25, alpha: 1))
ctx.setLineWidth(s * 0.03)
ctx.move(to: centre)
ctx.addLine(to: CGPoint(x: centre.x + cos(needleAngle) * radius * 0.86, y: centre.y + sin(needleAngle) * radius * 0.86))
ctx.strokePath()
ctx.setFillColor(CGColor(red: 1, green: 1, blue: 1, alpha: 1))
ctx.fillEllipse(in: CGRect(x: centre.x - s * 0.04, y: centre.y - s * 0.04, width: s * 0.08, height: s * 0.08))

// Ruler along the bottom.
let rulerY = s * 0.2
ctx.setFillColor(CGColor(red: 1, green: 1, blue: 1, alpha: 0.92))
ctx.fill(CGRect(x: s * 0.16, y: rulerY - s * 0.05, width: s * 0.68, height: s * 0.1))
ctx.setStrokeColor(CGColor(red: 0.13, green: 0.14, blue: 0.40, alpha: 1))
for i in 0...16 {
    let x = s * 0.18 + CGFloat(i) * (s * 0.64 / 16)
    ctx.setLineWidth(s * 0.008)
    ctx.move(to: CGPoint(x: x, y: rulerY + s * 0.05))
    ctx.addLine(to: CGPoint(x: x, y: rulerY + s * (i % 4 == 0 ? -0.0 : 0.02)))
    ctx.strokePath()
}

guard let image = ctx.makeImage() else { fatalError("no image") }
let rep = NSBitmapImageRep(cgImage: image)
try! rep.representation(using: .png, properties: [:])!.write(to: URL(fileURLWithPath: output))
print("wrote \(output)")
