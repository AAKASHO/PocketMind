import ActivityKit
import SwiftUI
import WidgetKit

// "Editorial Ink & Clay" tokens (core-designsystem/Theme.kt).
private enum Clay {
    static let background = Color(red: 0xFA / 255, green: 0xF7 / 255, blue: 0xF2 / 255)
    static let track = Color(red: 0xE6 / 255, green: 0xDF / 255, blue: 0xD3 / 255)
    static let accent = Color(red: 0x9A / 255, green: 0x4A / 255, blue: 0x32 / 255)
    /// Lighter clay for the Dynamic Island, which is always black.
    static let accentOnBlack = Color(red: 0xE0 / 255, green: 0x93 / 255, blue: 0x78 / 255)
    static let ink = Color(red: 0x1E / 255, green: 0x1A / 255, blue: 0x17 / 255)
    static let inkMuted = Color(red: 0x7C / 255, green: 0x73 / 255, blue: 0x69 / 255)
    static let ok = Color(red: 0x3F / 255, green: 0x7A / 255, blue: 0x4F / 255)

    static func serif(_ size: CGFloat) -> Font { .custom("Fraunces", size: size) }
    static func sans(_ size: CGFloat) -> Font { .custom("Plus Jakarta Sans", size: size) }
    static func mono(_ size: CGFloat) -> Font { .custom("JetBrains Mono", size: size).monospacedDigit() }
}

private extension PocketMindProgressAttributes {
    func symbol(_ state: ContentState) -> String {
        if state.waiting { return "wifi.slash" }
        return kind == "download" ? "arrow.down.circle.fill" : "doc.text.fill"
    }
    var verb: String { kind == "download" ? "Model download" : "Importing document" }
}

private extension PocketMindProgressAttributes.ContentState {
    var percentText: String {
        if finished { return failed ? "!" : "100%" }
        return indeterminate ? "…" : "\(Int((fraction * 100).rounded()))%"
    }
    func tint(onBlack: Bool) -> Color {
        if waiting && !finished { return onBlack ? Color.orange : Clay.inkMuted }
        if finished { return failed ? Color.red : (onBlack ? Color.green : Clay.ok) }
        return onBlack ? Clay.accentOnBlack : Clay.accent
    }
}

private struct ProgressBar: View {
    let state: PocketMindProgressAttributes.ContentState
    let onBlack: Bool

    var body: some View {
        if state.indeterminate && !state.finished {
            ProgressView().progressViewStyle(.linear).tint(state.tint(onBlack: onBlack))
        } else {
            ProgressView(value: min(max(state.fraction, 0), 1))
                .progressViewStyle(.linear)
                .tint(state.tint(onBlack: onBlack))
        }
    }
}

private struct LockScreenView: View {
    let attributes: PocketMindProgressAttributes
    let state: PocketMindProgressAttributes.ContentState

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                Image(systemName: attributes.symbol(state)).foregroundStyle(state.tint(onBlack: false))
                Text(attributes.verb.uppercased()).font(Clay.sans(11)).tracking(1.2).foregroundStyle(Clay.inkMuted)
                Spacer()
                Text(state.percentText).font(Clay.mono(15)).foregroundStyle(Clay.ink)
            }
            Text(attributes.title).font(Clay.serif(19)).foregroundStyle(Clay.ink).lineLimit(1)
            ProgressBar(state: state, onBlack: false)
            Text(state.detail).font(Clay.sans(12)).foregroundStyle(Clay.inkMuted).lineLimit(1)
        }
        .padding(16)
        .activityBackgroundTint(Clay.background)
        .activitySystemActionForegroundColor(Clay.accent)
    }
}

struct ProgressLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: PocketMindProgressAttributes.self) { context in
            LockScreenView(attributes: context.attributes, state: context.state)
        } dynamicIsland: { context in
            let tint = context.state.tint(onBlack: true)
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    Image(systemName: context.attributes.symbol(context.state)).font(.title2).foregroundStyle(tint)
                }
                DynamicIslandExpandedRegion(.trailing) {
                    Text(context.state.percentText).font(Clay.mono(20)).foregroundStyle(.white)
                }
                DynamicIslandExpandedRegion(.center) {
                    Text(context.attributes.title).font(Clay.serif(16)).lineLimit(1)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    VStack(alignment: .leading, spacing: 6) {
                        ProgressBar(state: context.state, onBlack: true)
                        Text(context.state.detail).font(Clay.sans(12)).foregroundStyle(.secondary).lineLimit(1)
                    }
                }
            } compactLeading: {
                Image(systemName: context.attributes.symbol(context.state)).foregroundStyle(tint)
            } compactTrailing: {
                Text(context.state.percentText).font(Clay.mono(12)).foregroundStyle(tint)
            } minimal: {
                Image(systemName: context.attributes.symbol(context.state)).foregroundStyle(tint)
            }
            .keylineTint(tint)
        }
    }
}

@main
struct PocketMindWidgets: WidgetBundle {
    var body: some Widget {
        ProgressLiveActivity()
    }
}
