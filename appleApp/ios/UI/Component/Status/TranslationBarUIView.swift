import FlareAppleCore
import FlareAppleUI
import KotlinSharedUI
import UIKit

/// Manual-layout inline translation action/status bar for UIKit timeline views.
final class TranslationBarUIView: UIView, ManualLayoutMeasurable, TimelineHeightProviding {
    private static let iconSpacing: CGFloat = 4
    private static let verticalPadding: CGFloat = 2
    private static let minimumHitHeight: CGFloat = 28
    private static let maxVerticalHitOutset: CGFloat = 2

    private let iconView = UIImageView()
    private let spinner = UIActivityIndicatorView(style: .medium)
    private let titleLabel = UILabel()
    private lazy var tapRecognizer = UITapGestureRecognizer(target: self, action: #selector(handleTap))

    private var currentState: TranslationBarState?
    private var currentCategory: UIContentSizeCategory = FlareDynamicType.defaultContentSizeCategory
    private var onTap: (() -> Void)?
    private var configuredIconKey: IconKey?
    private var cachedIconAspectRatio: CGFloat = 1

    private struct IconKey: Equatable {
        enum Kind: Equatable {
            case language
            case warning
        }
        let kind: Kind
        let pointSize: CGFloat
        let targetHeight: CGFloat
    }

    override init(frame: CGRect) {
        super.init(frame: frame)
        commonInit()
    }

    required init?(coder: NSCoder) {
        super.init(coder: coder)
        commonInit()
    }

    private func commonInit() {
        iconView.isUserInteractionEnabled = false
        iconView.isHidden = true

        spinner.hidesWhenStopped = false
        spinner.isUserInteractionEnabled = false
        spinner.isHidden = true

        titleLabel.numberOfLines = 1
        titleLabel.lineBreakMode = .byTruncatingTail
        titleLabel.adjustsFontForContentSizeCategory = false
        titleLabel.isUserInteractionEnabled = false

        addSubview(iconView)
        addSubview(spinner)
        addSubview(titleLabel)
        addGestureRecognizer(tapRecognizer)
        tapRecognizer.isEnabled = false
        isAccessibilityElement = true
    }

    func configure(
        state: TranslationBarState,
        preferredContentSizeCategory: UIContentSizeCategory,
        onTap: @escaping () -> Void
    ) {
        let normalizedCategory = FlareDynamicType.normalized(preferredContentSizeCategory)
        let labelText = TranslationBarFormatting.label(for: state)
        let font = captionFont(for: normalizedCategory)

        currentState = state
        currentCategory = normalizedCategory
        self.onTap = onTap

        titleLabel.font = font
        titleLabel.text = labelText

        switch state.status {
        case .idle, .translated:
            tintColor = .tintColor
            iconView.tintColor = .tintColor
            titleLabel.textColor = .tintColor
            applyIcon(kind: .language, font: font)
            iconView.isHidden = false
            spinner.stopAnimating()
            spinner.isHidden = true
            tapRecognizer.isEnabled = true
            accessibilityTraits = .button
        case .translating:
            tintColor = .flarePostSecondaryLabel
            spinner.color = .flarePostSecondaryLabel
            titleLabel.textColor = .flarePostSecondaryLabel
            iconView.isHidden = true
            spinner.isHidden = false
            if !spinner.isAnimating {
                spinner.startAnimating()
            }
            tapRecognizer.isEnabled = false
            accessibilityTraits = [.staticText, .notEnabled]
        case .failed:
            tintColor = .systemRed
            iconView.tintColor = .systemRed
            titleLabel.textColor = .systemRed
            applyIcon(kind: .warning, font: font)
            iconView.isHidden = false
            spinner.stopAnimating()
            spinner.isHidden = true
            tapRecognizer.isEnabled = true
            accessibilityTraits = .button
        }

        accessibilityLabel = labelText
        invalidateIntrinsicContentSize()
        setNeedsLayout()
    }

    func reset() {
        currentState = nil
        onTap = nil
        configuredIconKey = nil
        tapRecognizer.isEnabled = false
        spinner.stopAnimating()
        spinner.transform = .identity
        spinner.isHidden = true
        iconView.image = nil
        iconView.preferredSymbolConfiguration = nil
        iconView.isHidden = true
        titleLabel.text = nil
        accessibilityLabel = nil
        accessibilityTraits = []
        invalidateIntrinsicContentSize()
        setNeedsLayout()
    }

    func prepareForPoolRemoval() {
        reset()
        removeFromSuperview()
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        guard window != nil, currentState?.status == .translating else { return }
        spinner.startAnimating()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        performLayout(width: bounds.width, assignFrames: true)
    }

    override func sizeThatFits(_ size: CGSize) -> CGSize {
        guard let state = currentState else { return .zero }
        let width = size.width.isFinite && size.width > 0 ? size.width : CGFloat.greatestFiniteMagnitude
        let metrics = layoutMetrics(width: width, status: state.status)
        let fittingWidth = size.width.isFinite && size.width < CGFloat.greatestFiniteMagnitude / 2
            ? size.width
            : metrics.interactiveWidth
        return CGSize(width: fittingWidth, height: metrics.totalHeight)
    }

    override var intrinsicContentSize: CGSize {
        guard let state = currentState else {
            return CGSize(width: UIView.noIntrinsicMetric, height: 0)
        }
        let width = bounds.width > 0 ? bounds.width : CGFloat.greatestFiniteMagnitude
        let metrics = layoutMetrics(width: width, status: state.status)
        return CGSize(width: metrics.interactiveWidth, height: metrics.totalHeight)
    }

    func timelineHeight(for width: CGFloat) -> CGFloat? {
        guard currentState != nil, width > 0, width.isFinite else { return nil }
        return ceil(performLayout(width: width, assignFrames: false))
    }

    override func systemLayoutSizeFitting(
        _ targetSize: CGSize,
        withHorizontalFittingPriority horizontalFittingPriority: UILayoutPriority,
        verticalFittingPriority: UILayoutPriority
    ) -> CGSize {
        let width = targetSize.width > 0 && targetSize.width.isFinite ? targetSize.width : bounds.width
        return CGSize(width: width, height: timelineHeight(for: width) ?? 0)
    }

    override func point(inside point: CGPoint, with event: UIEvent?) -> Bool {
        guard !isHidden, isUserInteractionEnabled, alpha > 0.01,
              let state = currentState, bounds.width > 0 else {
            return false
        }
        let metrics = layoutMetrics(width: bounds.width, status: state.status)
        let verticalOutset = max(0, min(Self.maxVerticalHitOutset, (Self.minimumHitHeight - metrics.totalHeight) / 2))
        let hitRect = CGRect(
            x: 0,
            y: -verticalOutset,
            width: metrics.interactiveWidth,
            height: bounds.height + verticalOutset * 2
        )
        return hitRect.contains(point)
    }

    override func accessibilityActivate() -> Bool {
        guard let state = currentState, state.status != .translating else {
            return false
        }
        onTap?()
        return true
    }

    @objc private func handleTap() {
        guard let state = currentState, state.status != .translating else { return }
        onTap?()
    }

    private func captionFont(for category: UIContentSizeCategory) -> UIFont {
        UIFont.preferredFont(
            forTextStyle: .caption1,
            compatibleWith: UITraitCollection(preferredContentSizeCategory: category)
        )
    }

    private func targetIconHeight(for font: UIFont) -> CGFloat {
        max(ceil(font.capHeight), 1)
    }

    private func applyIcon(kind: IconKey.Kind, font: UIFont) {
        let targetHeight = targetIconHeight(for: font)
        let key = IconKey(kind: kind, pointSize: font.pointSize, targetHeight: targetHeight)
        guard configuredIconKey != key else { return }
        configuredIconKey = key

        switch kind {
        case .language:
            iconView.contentMode = .center
            iconView.preferredSymbolConfiguration =
                FontAwesomeIcon.language.opticalMetrics.symbolConfiguration(forTargetHeight: targetHeight)
            iconView.image = UIImage(fontAwesome: .language)
            cachedIconAspectRatio = FontAwesomeIcon.language.opticalMetrics.aspectRatio
        case .warning:
            iconView.contentMode = .scaleAspectFit
            iconView.preferredSymbolConfiguration = nil
            let config = UIImage.SymbolConfiguration(font: font, scale: .medium)
            let image = UIImage(systemName: "exclamationmark.triangle", withConfiguration: config)
            iconView.image = image
            if let size = image?.size, size.height > 0 {
                cachedIconAspectRatio = size.width / size.height
            } else {
                cachedIconAspectRatio = 1
            }
        }
    }

    private struct LayoutMetrics {
        let iconSize: CGSize
        let labelWidth: CGFloat
        let labelHeight: CGFloat
        let rowHeight: CGFloat
        let totalHeight: CGFloat
        let interactiveWidth: CGFloat
    }

    private func layoutMetrics(width: CGFloat, status: TranslationBarState.Status) -> LayoutMetrics {
        let font = captionFont(for: currentCategory)
        let iconHeight = targetIconHeight(for: font)
        let iconSize: CGSize
        switch status {
        case .idle, .translated:
            iconSize = FontAwesomeIcon.language.opticalMetrics.size(forTargetHeight: iconHeight)
        case .translating:
            iconSize = CGSize(width: iconHeight, height: iconHeight)
        case .failed:
            let height = min(ceil(font.lineHeight), iconHeight + 2)
            iconSize = CGSize(width: ceil(height * cachedIconAspectRatio), height: height)
        }

        let labelHeight = ceil(font.lineHeight)
        let availableLabelWidth = max(width - iconSize.width - Self.iconSpacing, 0)
        let measuredLabelWidth = min(
            ceil(titleLabel.sizeThatFits(CGSize(width: availableLabelWidth, height: labelHeight)).width),
            availableLabelWidth
        )
        let rowHeight = ceil(max(iconSize.height, labelHeight))
        let totalHeight = rowHeight + Self.verticalPadding * 2
        let interactiveWidth = min(width, ceil(iconSize.width + Self.iconSpacing + measuredLabelWidth))

        return LayoutMetrics(
            iconSize: iconSize,
            labelWidth: measuredLabelWidth,
            labelHeight: labelHeight,
            rowHeight: rowHeight,
            totalHeight: totalHeight,
            interactiveWidth: interactiveWidth
        )
    }

    @discardableResult
    private func performLayout(width: CGFloat, assignFrames: Bool) -> CGFloat {
        guard let state = currentState, width > 0, width.isFinite else { return 0 }
        let metrics = layoutMetrics(width: width, status: state.status)

        if assignFrames {
            let contentY = (bounds.height - metrics.rowHeight) / 2
            let iconFrame = CGRect(
                x: 0,
                y: contentY + (metrics.rowHeight - metrics.iconSize.height) / 2,
                width: metrics.iconSize.width,
                height: metrics.iconSize.height
            )
            if state.status == .translating {
                iconView.frame = .zero
                spinner.transform = .identity
                let nativeSize = spinner.intrinsicContentSize
                let baseWidth = max(nativeSize.width, 1)
                let baseHeight = max(nativeSize.height, 1)
                spinner.bounds = CGRect(origin: .zero, size: CGSize(width: baseWidth, height: baseHeight))
                spinner.center = CGPoint(x: iconFrame.midX, y: iconFrame.midY)
                spinner.transform = CGAffineTransform(
                    scaleX: metrics.iconSize.width / baseWidth,
                    y: metrics.iconSize.height / baseHeight
                )
            } else {
                spinner.transform = .identity
                spinner.frame = .zero
                iconView.frame = iconFrame
            }

            titleLabel.frame = CGRect(
                x: metrics.iconSize.width + Self.iconSpacing,
                y: contentY + (metrics.rowHeight - metrics.labelHeight) / 2,
                width: metrics.labelWidth,
                height: metrics.labelHeight
            )
        }

        return metrics.totalHeight
    }
}
