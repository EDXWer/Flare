import CoreGraphics
import Foundation
import KotlinSharedUI

public let galleryMediaTextEstimatedHeight: CGFloat = 46

public func resolveGalleryPostTextContent(
    post: UiTimelineV2.Post,
    showOriginalWithTranslation: Bool,
    expandContentWarning: Bool
) -> [UiRichText] {
    let isTranslated = post.translationDisplayState == .translated
    let bodyTexts = post.content
        .visiblePostText(translated: isTranslated, showOriginal: showOriginalWithTranslation)
        .filter { !$0.isEmpty }
    let cwTexts = post.contentWarning?
        .visiblePostText(translated: isTranslated, showOriginal: showOriginalWithTranslation)
        .filter { !$0.isEmpty } ?? []
    if !cwTexts.isEmpty && (!expandContentWarning || bodyTexts.isEmpty) {
        return cwTexts
    }
    return bodyTexts
}

public func resolveGalleryFeedMediaText(
    feed: UiTimelineV2.Feed,
    showOriginalWithTranslation: Bool
) -> (text: String, isTitle: Bool)? {
    if let title = feed.visibleTitle(showOriginal: showOriginalWithTranslation),
       !title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
        return (text: title, isTitle: true)
    }
    if let description = feed.visibleDescription(showOriginal: showOriginalWithTranslation),
       !description.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
        return (text: description, isTitle: false)
    }
    return nil
}

public func galleryEstimatedMediaTextHeight(
    post: UiTimelineV2.Post,
    galleryContentDisplay: GalleryContentDisplay,
    showOriginalWithTranslation: Bool,
    expandContentWarning: Bool
) -> CGFloat {
    guard galleryContentDisplay.resolve(preferred: post.preferredShowGalleryContent) else {
        return 0
    }
    let contents = resolveGalleryPostTextContent(
        post: post,
        showOriginalWithTranslation: showOriginalWithTranslation,
        expandContentWarning: expandContentWarning
    )
    return contents.isEmpty ? 0 : galleryMediaTextEstimatedHeight
}

public func galleryEstimatedMediaTextHeight(
    feed: UiTimelineV2.Feed,
    galleryContentDisplay: GalleryContentDisplay,
    showOriginalWithTranslation: Bool
) -> CGFloat {
    guard galleryContentDisplay.resolve(preferred: feed.preferredShowGalleryContent) else {
        return 0
    }
    return resolveGalleryFeedMediaText(
        feed: feed,
        showOriginalWithTranslation: showOriginalWithTranslation
    ) == nil ? 0 : galleryMediaTextEstimatedHeight
}
