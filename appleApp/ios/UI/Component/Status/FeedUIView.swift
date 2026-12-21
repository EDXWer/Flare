import UIKit
import KotlinSharedUI
import SwiftUI
import FlareAppleCore
import FlareAppleUI

/// UIKit port of `FeedView`.
///
/// The rest of the UIKit timeline uses manual frame layout, so this view does
/// the same to keep the date and thumbnail anchored to the full timeline width.
final class FeedUIView: UIView, UIGestureRecognizerDelegate, ManualLayoutMeasurable, TimelineHeightProviding {
    var onOpenURL: ((URL) -> Void)?

    private var data: UiTimelineV2.Feed?
    private var showTranslate: Bool = true
    private var showOriginalWithTranslation: Bool = false

    private static let verticalSpacing: CGFloat = 4
    private static let horizontalSpacing: CGFloat = 8
    private static let sourceIconSize: CGFloat = 20
    private static let mediaSize: CGFloat = 72

    private let sourceIcon: NetworkImageView = {
        let v = NetworkImageView()
        v.contentMode = .scaleAspectFit
        v.clipsToBounds = true
        return v
    }()

    private let sourceName: UILabel = {
        let l = UILabel()
        l.textColor = .flareLabel
        l.font = .preferredFont(forTextStyle: .footnote)
        l.numberOfLines = 0
        l.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        return l
    }()

    private let translationBar = TranslationBarUIView()
    private lazy var articleAccessibilityElement: FeedArticleAccessibilityElement = {
        let element = FeedArticleAccessibilityElement(accessibilityContainer: self)
        element.accessibilityTraits = .button
        element.onActivate = { [weak self] in self?.onTap() }
        return element
    }()

    private let dateLabel: DateTimeUILabel = {
        let l = DateTimeUILabel()
        l.font = .preferredFont(forTextStyle: .footnote)
        l.textColor = .secondaryLabel
        return l
    }()

    private let titleLabel: UILabel = {
        let l = UILabel()
        l.textColor = .flareLabel
        l.font = .preferredFont(forTextStyle: .body)
        l.numberOfLines = 0
        return l
    }()

    private let descriptionLabel: UILabel = {
        let l = UILabel()
        l.font = .preferredFont(forTextStyle: .caption1)
        l.textColor = .secondaryLabel
        l.numberOfLines = 5
        l.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        return l
    }()

    private let mediaView: NetworkImageView = {
        let v = NetworkImageView()
        v.contentMode = .scaleAspectFill
        v.clipsToBounds = true
        v.layer.cornerRadius = 8
        return v
    }()

    override init(frame: CGRect) {
        super.init(frame: frame)
        addSubview(sourceIcon)
        addSubview(sourceName)
        addSubview(dateLabel)
        translationBar.isHidden = true
        addSubview(translationBar)
        addSubview(titleLabel)
        addSubview(descriptionLabel)
        addSubview(mediaView)

        let tap = UITapGestureRecognizer(target: self, action: #selector(onTap))
        tap.cancelsTouchesInView = false
        tap.delegate = self
        addGestureRecognizer(tap)
        isAccessibilityElement = true
        registerForTraitChanges([UITraitPreferredContentSizeCategory.self]) { (view: FeedUIView, _) in
            view.refreshTranslationBarForTraitChange()
            view.invalidateIntrinsicContentSize()
            view.setNeedsLayout()
        }
    }

    private func refreshTranslationBarForTraitChange() {
        guard showTranslate, let bar = data?.translationBar else { return }
        configureTranslationBar(bar)
    }

    private func configureTranslationBar(_ bar: TranslationBarState) {
        let category = FlareDynamicType.normalized(traitCollection.preferredContentSizeCategory)
        translationBar.isHidden = false
        translationBar.configure(
            state: bar,
            preferredContentSizeCategory: category
        ) { [weak self] in
            ClickContextKt.onClicked(bar.clickEvent)(
                ClickContext(launcher: AppleUriLauncher(openUrl: OpenURLAction { [weak self] url in
                    self?.onOpenURL?(url)
                    return .handled
                }))
            )
        }
    }

    required init?(coder: NSCoder) { fatalError("init(coder:) not supported") }

    override func layoutSubviews() {
        super.layoutSubviews()
        performLayout(width: bounds.width, assignFrames: true)
    }

    override var intrinsicContentSize: CGSize {
        guard bounds.width > 0 else {
            return CGSize(width: UIView.noIntrinsicMetric, height: UIView.noIntrinsicMetric)
        }
        return CGSize(width: UIView.noIntrinsicMetric, height: estimatedHeight(for: bounds.width))
    }

    override func systemLayoutSizeFitting(
        _ targetSize: CGSize,
        withHorizontalFittingPriority horizontalFittingPriority: UILayoutPriority,
        verticalFittingPriority: UILayoutPriority
    ) -> CGSize {
        let fittingWidth = targetSize.width > 0 ? targetSize.width : bounds.width
        guard fittingWidth > 0, fittingWidth.isFinite else {
            return super.systemLayoutSizeFitting(
                targetSize,
                withHorizontalFittingPriority: horizontalFittingPriority,
                verticalFittingPriority: verticalFittingPriority
            )
        }
        return CGSize(width: fittingWidth, height: estimatedHeight(for: fittingWidth))
    }

    override func sizeThatFits(_ size: CGSize) -> CGSize {
        CGSize(width: size.width, height: timelineHeight(for: size.width) ?? 0)
    }

    func timelineHeight(for width: CGFloat) -> CGFloat? {
        guard width > 0, width.isFinite else { return nil }
        return estimatedHeight(for: width)
    }

    func prepareForFitting(width: CGFloat) {
        guard width > 0, width.isFinite else { return }
        bounds = CGRect(x: bounds.minX, y: bounds.minY, width: width, height: bounds.height)
        setNeedsLayout()
    }

    func estimatedHeight(for width: CGFloat) -> CGFloat {
        guard width > 0, width.isFinite else { return 0 }
        return ceil(performLayout(width: width, assignFrames: false))
    }

    @discardableResult
    private func performLayout(width: CGFloat, assignFrames: Bool) -> CGFloat {
        guard width > 0, width.isFinite else { return 0 }

        let header = headerMetrics(width: width)
        var y: CGFloat = 0

        if assignFrames {
            if !sourceIcon.isHidden {
                sourceIcon.frame = CGRect(
                    x: 0,
                    y: y + (header.height - Self.sourceIconSize) / 2,
                    width: Self.sourceIconSize,
                    height: Self.sourceIconSize
                )
            }
            sourceName.frame = CGRect(
                x: header.sourceNameX,
                y: y + (header.height - header.sourceNameHeight) / 2,
                width: header.sourceNameWidth,
                height: header.sourceNameHeight
            )
            if !dateLabel.isHidden {
                dateLabel.frame = CGRect(
                    x: header.dateX,
                    y: y + (header.height - header.dateSize.height) / 2,
                    width: header.dateSize.width,
                    height: header.dateSize.height
                )
            }
        }
        y += header.height

        if !translationBar.isHidden {
            y += Self.verticalSpacing
            let barHeight = childHeight(of: translationBar, for: width)
            if assignFrames {
                translationBar.frame = CGRect(x: 0, y: y, width: width, height: barHeight)
            }
            y += barHeight
        }

        if !titleLabel.isHidden {
            y += Self.verticalSpacing
            let titleHeight = estimatedLabelHeight(titleLabel, width: width)
            if assignFrames {
                titleLabel.frame = CGRect(x: 0, y: y, width: width, height: titleHeight)
            }
            y += titleHeight
        }

        if hasVisibleBody {
            y += Self.verticalSpacing
            let descriptionWidth = bodyDescriptionWidth(for: width)
            let descriptionHeight = descriptionLabel.isHidden
                ? 0
                : estimatedLabelHeight(descriptionLabel, width: descriptionWidth)
            let mediaSize = bodyMediaSize(for: width)
            let bodyHeight = max(descriptionHeight, mediaView.isHidden ? 0 : mediaSize.height)

            if assignFrames {
                if !descriptionLabel.isHidden {
                    descriptionLabel.frame = CGRect(
                        x: 0,
                        y: y,
                        width: descriptionWidth,
                        height: descriptionHeight
                    )
                }
                if !mediaView.isHidden {
                    let mediaX = descriptionLabel.isHidden ? 0 : max(width - mediaSize.width, 0)
                    mediaView.frame = CGRect(
                        x: mediaX,
                        y: y,
                        width: mediaSize.width,
                        height: mediaSize.height
                    )
                }
            }
            y += bodyHeight
        }

        if assignFrames && !translationBar.isHidden {
            let bodyTop = translationBar.frame.maxY
            articleAccessibilityElement.accessibilityFrameInContainerSpace = CGRect(
                x: 0,
                y: bodyTop,
                width: width,
                height: max(0, ceil(y) - bodyTop)
            )
        }

        return ceil(y)
    }

    private var hasVisibleBody: Bool {
        !descriptionLabel.isHidden || !mediaView.isHidden
    }

    private struct HeaderMetrics {
        let height: CGFloat
        let sourceNameX: CGFloat
        let sourceNameWidth: CGFloat
        let sourceNameHeight: CGFloat
        let dateX: CGFloat
        let dateSize: CGSize
    }

    private func headerMetrics(width: CGFloat) -> HeaderMetrics {
        var leadingX: CGFloat = 0
        if !sourceIcon.isHidden {
            leadingX += Self.sourceIconSize + Self.horizontalSpacing
        }

        let dateSize = dateLabel.isHidden ? .zero : dateLabel.intrinsicContentSize.ceilPositive()

        var trailingX = width
        let dateX: CGFloat
        if dateSize.width > 0 {
            trailingX -= dateSize.width
            dateX = trailingX
        } else {
            dateX = width
        }

        let trailingSpacing = dateSize.width > 0 ? Self.horizontalSpacing : 0
        let sourceNameWidth = max(trailingX - leadingX - trailingSpacing, 1)
        let sourceNameHeight = estimatedLabelHeight(sourceName, width: sourceNameWidth)
        let height = max(
            sourceIcon.isHidden ? 0 : Self.sourceIconSize,
            sourceNameHeight,
            dateSize.height
        )

        return HeaderMetrics(
            height: ceil(height),
            sourceNameX: leadingX,
            sourceNameWidth: sourceNameWidth,
            sourceNameHeight: sourceNameHeight,
            dateX: dateX,
            dateSize: dateSize
        )
    }

    private func bodyDescriptionWidth(for width: CGFloat) -> CGFloat {
        if mediaView.isHidden {
            return width
        }
        if descriptionLabel.isHidden {
            return width
        }
        return max(width - bodyMediaSize(for: width).width - Self.horizontalSpacing, 1)
    }

    private func bodyMediaSize(for width: CGFloat) -> CGSize {
        guard !mediaView.isHidden else { return .zero }
        if descriptionLabel.isHidden {
            return CGSize(width: width, height: width * 9 / 16)
        }
        return CGSize(width: Self.mediaSize, height: Self.mediaSize)
    }

    private func estimatedLabelHeight(_ label: UILabel, width: CGFloat) -> CGFloat {
        guard !label.isHidden, width > 0, width.isFinite, label.text?.isEmpty == false else { return 0 }
        label.preferredMaxLayoutWidth = width
        let size = label.sizeThatFits(
            CGSize(width: width, height: CGFloat.greatestFiniteMagnitude)
        )
        if label.numberOfLines > 0 {
            let lineHeight = label.font.lineHeight
            return ceil(min(size.height, lineHeight * CGFloat(label.numberOfLines)))
        }
        return ceil(size.height)
    }

    func configure(
        data: UiTimelineV2.Feed,
        showTranslate: Bool = true,
        showOriginalWithTranslation: Bool = false
    ) {
        self.data = data
        self.showTranslate = showTranslate
        self.showOriginalWithTranslation = showOriginalWithTranslation

        if let media = data.source.media {
            sourceIcon.isHidden = false
            sourceIcon.setImage(media: media)
        } else {
            sourceIcon.isHidden = true
            sourceIcon.cancelImageLoad()
        }
        sourceName.text = data.source.name

        if showTranslate, let bar = data.translationBar {
            configureTranslationBar(bar)
        } else {
            translationBar.reset()
            translationBar.isHidden = true
        }

        if let date = data.actualCreatedAt {
            dateLabel.isHidden = false
            dateLabel.set(data: date)
        } else {
            dateLabel.isHidden = true
        }

        let visibleTitle = data.visibleTitle(showOriginal: showOriginalWithTranslation)
        if let title = visibleTitle, !title.isEmpty {
            titleLabel.isHidden = false
            titleLabel.text = title
        } else {
            titleLabel.isHidden = true
            titleLabel.text = nil
        }

        let visibleDescription = data.visibleDescription(showOriginal: showOriginalWithTranslation)
        if let description = visibleDescription, !description.isEmpty {
            descriptionLabel.isHidden = false
            descriptionLabel.text = description
        } else {
            descriptionLabel.isHidden = true
            descriptionLabel.text = nil
        }

        if let media = data.media {
            mediaView.isHidden = false
            mediaView.setImage(media: media)
        } else {
            mediaView.isHidden = true
            mediaView.cancelImageLoad()
        }

        let feedAccessibilityLabel = [
            data.source.name,
            visibleTitle,
            visibleDescription,
            data.media?.accessibleDescription,
            dateLabel.isHidden ? nil : (dateLabel.accessibilityLabel ?? dateLabel.text),
        ]
        .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
        .filter { !$0.isEmpty }
        .joined(separator: ", ")

        isAccessibilityElement = translationBar.isHidden
        if isAccessibilityElement {
            accessibilityLabel = feedAccessibilityLabel
            accessibilityTraits = .button
            accessibilityElements = nil
        } else {
            accessibilityLabel = nil
            accessibilityTraits = []
            articleAccessibilityElement.accessibilityLabel = feedAccessibilityLabel
            articleAccessibilityElement.accessibilityFrameInContainerSpace = .zero
            accessibilityElements = [translationBar, articleAccessibilityElement]
        }

        invalidateIntrinsicContentSize()
        setNeedsLayout()
    }

    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        var current = touch.view
        while let view = current, view !== self {
            if view is TranslationBarUIView || view is UIControl {
                return false
            }
            current = view.superview
        }
        return true
    }

    @objc private func onTap() {
        guard let data = data else { return }
        data.onClicked(ClickContext(launcher: AppleUriLauncher(openUrl: OpenURLAction { [weak self] url in
            self?.onOpenURL?(url)
            return .handled
        })))
    }
}

private final class FeedArticleAccessibilityElement: UIAccessibilityElement {
    var onActivate: (() -> Void)?

    override func accessibilityActivate() -> Bool {
        guard let onActivate else { return false }
        onActivate()
        return true
    }
}

private extension CGSize {
    func ceilPositive() -> CGSize {
        CGSize(width: ceil(max(width, 0)), height: ceil(max(height, 0)))
    }
}
