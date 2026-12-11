import Shared
import UIKit

/// Hands a place to the user's map app as a `MapAction`, through the links `MapLinks` gives, as
/// Android does: Google Maps when it is installed, else Apple Maps, else Google Maps on the web.
/// Used by the trip details' map button and the walk alert's "Open map". Looking for Google Maps
/// needs `comgooglemaps` in the Info.plist's `LSApplicationQueriesSchemes`; without it
/// `canOpenURL` is always false.
///
/// Neither app may be installed: Apple Maps can be deleted too. Its link is a web link for that
/// reason, which then opens Apple's web map in the browser; should even that fail, Google Maps on
/// the web is tried.
enum MapsApp {
    /// What the walk's map button offers on iOS. No link starts navigation here (`MapLinks`), so
    /// "Start navigation" would only repeat "Walking route" and is left out.
    static let actions: [MapAction] = [.showOnMap, .walkingRoute]

    /// `action` as iOS offers it: a navigation saved on another platform's terms is the route.
    static func offered(_ action: MapAction) -> MapAction {
        action == .navigate ? .walkingRoute : action
    }

    static func open(_ action: MapAction, latitude: Double, longitude: Double, name: String?) {
        let links = MapLinks.shared.uris(platform: .ios, action: action, latitude: latitude, longitude: longitude, name: name)
            .compactMap(URL.init(string:))
        open(links[...])
    }

    /// Opens the first of `links` that opens: an app's own link only when it is installed, a web
    /// link unless opening it fails.
    private static func open(_ links: ArraySlice<URL>) {
        guard let link = links.first else { return }
        let application = UIApplication.shared
        let rest = links.dropFirst()
        if MapLinks.shared.isWebLink(uri: link.absoluteString) {
            application.open(link) { opened in
                if !opened { open(rest) }
            }
        } else if application.canOpenURL(link) {
            application.open(link)
        } else {
            open(rest)
        }
    }
}
