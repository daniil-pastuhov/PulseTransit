import CoreLocation
import MapKit
import Shared
import SwiftUI

/// A walk's small map in a route's details (`walkMap` in `TripDetails.kt`): its way, the pin it
/// leads to, named, and the user's position where location access is already granted (never asked
/// for from here). As on Android it is still: no scrolling, zooming or rotating, so the sheet scrolls
/// over it, and a tap runs `onTap` (the walk's map action), announced as `actionLabel`.
///
/// A live `MKMapView` rather than an `MKMapSnapshotter` image, although the snapshot is the
/// closer analogue of Android's lite mode: the map view draws Apple's logo and "Legal" link itself,
/// as MapKit's terms require, keeps the link working, follows light and dark by itself and draws the
/// user's dot, where a snapshot carries no attribution and leaves all of that to the app. A route
/// has one to three walks, so a few map views in the sheet cost little. SwiftUI's `Map` draws no
/// lines before iOS 17, hence UIKit.
///
/// It shows only once MapKit reports the map fully drawn: without a network, or with tiles that
/// never come, it would be the line and pin on a blank box. Until then it is laid out at its full
/// size (a map view that is never laid out never loads) but takes no room in the row, draws nothing
/// and is neither read by VoiceOver nor tapped; then it opens out, so the rows below glide down
/// (it simply appears with Reduce Motion). A map that never loads stays hidden, as a walk without
/// one: no spinner, no message. It carries the gap above it, so a hidden map leaves none; give each
/// walk's map its own identity (`.id(map)`), so a changed walk starts hidden again.
struct WalkMapView: View {
    let map: WalkMap
    /// "Map of the walk to Jernbanetorget".
    let label: String
    let actionLabel: String
    let onTap: (() -> Void)?

    /// A fixed height, as on Android: the map shows a place, not text, and the row's width is what
    /// it is given.
    private static let height: CGFloat = 140
    /// The space above the map, part of what it opens out.
    private static let gap: CGFloat = 8

    @State private var loaded = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        WalkMapRepresentable(map: map, onTap: loaded ? onTap : nil, onLoaded: reveal)
            .frame(maxWidth: .infinity)
            .frame(height: Self.height)
            .clipShape(RoundedRectangle(cornerRadius: 12))
            .padding(.top, Self.gap)
            .opacity(loaded ? 1 : 0)
            // Laid out at its full height either way; until it has loaded it overflows a frame of
            // none, clipped away.
            .frame(height: loaded ? Self.height + Self.gap : 0, alignment: .top)
            .clipped()
            .allowsHitTesting(loaded)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(label)
            .accessibilityAddTraits(onTap == nil ? [] : .isButton)
            .accessibilityHint(onTap == nil ? "" : actionLabel)
            .accessibilityAction { if loaded { onTap?() } }
            .accessibilityIdentifier("tripDetails.walkMap")
            .accessibilityHidden(!loaded)
    }

    private func reveal() {
        guard !loaded else { return }
        withAnimation(reduceMotion ? nil : .easeOut(duration: 0.25)) { loaded = true }
    }
}

private struct WalkMapRepresentable: UIViewRepresentable {
    let map: WalkMap
    let onTap: (() -> Void)?
    /// Called once, when MapKit has fully drawn the map.
    let onLoaded: () -> Void

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> FittedMapView {
        let view = FittedMapView()
        view.delegate = context.coordinator
        view.isScrollEnabled = false
        view.isZoomEnabled = false
        view.isRotateEnabled = false
        view.isPitchEnabled = false
        view.showsCompass = false
        view.showsScale = false
        // The way, the pin and the streets' names are what the map is for; shops and cafés would
        // compete with the pin's name.
        view.pointOfInterestFilter = .excludingAll
        let tap = UITapGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.tapped))
        tap.delegate = context.coordinator
        view.addGestureRecognizer(tap)
        return view
    }

    func updateUIView(_ view: FittedMapView, context: Context) {
        context.coordinator.onTap = onTap
        context.coordinator.onLoaded = onLoaded
        view.show(map)
        // Only reads the permission: the map view never asks for it, and is not let near the
        // location without it.
        let granted = [.authorizedWhenInUse, .authorizedAlways].contains(context.coordinator.locationManager.authorizationStatus)
        if view.showsUserLocation != granted { view.showsUserLocation = granted }
    }

    final class Coordinator: NSObject, MKMapViewDelegate, UIGestureRecognizerDelegate {
        var onTap: (() -> Void)?
        var onLoaded: (() -> Void)?
        /// Asked only for its authorization status.
        let locationManager = CLLocationManager()

        /// A debug-only launch argument (`-PTWalkMapFails YES`) that treats every map as failed,
        /// to see the details without one; always false in release builds.
        private static let forcedFailure: Bool = {
            #if DEBUG
            UserDefaults.standard.bool(forKey: "PTWalkMapFails")
            #else
            false
            #endif
        }()

        @objc func tapped() { onTap?() }

        /// The map is shown only once it is fully drawn. A render that ends with tiles missing, or a
        /// failed load, leaves it hidden; a later full render (MapKit retries while it is on screen)
        /// still shows it.
        func mapViewDidFinishRenderingMap(_ mapView: MKMapView, fullyRendered: Bool) {
            guard fullyRendered, !Self.forcedFailure else { return }
            DispatchQueue.main.async { [weak self] in self?.onLoaded?() }
        }

        /// Stays hidden, with nothing said: the walk's button still hands it to the maps app.
        func mapViewDidFailLoadingMap(_ mapView: MKMapView, withError error: Error) {}

        /// Taps on the map's own controls (the "Legal" link) stay theirs.
        func gestureRecognizer(_ recognizer: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
            var view = touch.view
            while let current = view, !(current is MKMapView) {
                let type = String(describing: Swift.type(of: current))
                if current is UIControl || type.contains("Attribution") || type.contains("Legal") { return false }
                view = current.superview
            }
            return onTap != nil
        }

        func gestureRecognizer(_ recognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
            true
        }

        func mapView(_ mapView: MKMapView, rendererFor overlay: MKOverlay) -> MKOverlayRenderer {
            guard let line = overlay as? MKPolyline else { return MKOverlayRenderer(overlay: overlay) }
            let renderer = MKPolylineRenderer(polyline: line)
            renderer.strokeColor = UIColor(Palette.primary)
            renderer.lineWidth = 5
            renderer.lineCap = .round
            renderer.lineJoin = .round
            return renderer
        }

        func mapView(_ mapView: MKMapView, viewFor annotation: MKAnnotation) -> MKAnnotationView? {
            if annotation is MKUserLocation { return nil }
            let id = "walkDestination"
            let marker = mapView.dequeueReusableAnnotationView(withIdentifier: id) as? MKMarkerAnnotationView
                ?? MKMarkerAnnotationView(annotation: annotation, reuseIdentifier: id)
            marker.annotation = annotation
            marker.canShowCallout = false
            marker.titleVisibility = .visible
            // Not selectable: a tap on the pin is a tap on the map.
            marker.isEnabled = false
            return marker
        }

        func mapView(_ mapView: MKMapView, didAdd views: [MKAnnotationView]) {
            for view in views where view.annotation is MKUserLocation { view.isEnabled = false }
        }

        func mapView(_ mapView: MKMapView, didUpdate userLocation: MKUserLocation) {
            guard let location = userLocation.location else { return }
            (mapView as? FittedMapView)?.userLocated(location)
        }
    }
}

/// Keeps the camera fitted to the walk's line and pin, and to the user when they are near it, as
/// the map's size changes (it has none until laid out).
final class FittedMapView: MKMapView {
    private var shown: WalkMap?
    private var points: [CLLocationCoordinate2D] = []
    /// Where the user was first found, when near enough to the walk to be fitted in.
    private var nearUser: CLLocationCoordinate2D?
    private var fittedSize: CGSize = .zero

    /// Farther than this from every point of the walk, the user is left out of the camera, which
    /// would otherwise zoom out until the walk is a speck.
    private static let nearMeters: CLLocationDistance = 1000
    /// A lone pin's span, about Android's street-level zoom.
    private static let singlePointMeters: CLLocationDistance = 300

    func show(_ map: WalkMap) {
        if let shown, shown == map { return }
        shown = map
        removeOverlays(overlays)
        removeAnnotations(annotations.filter { !($0 is MKUserLocation) })
        let line = map.path.map { CLLocationCoordinate2D(latitude: $0.latitude, longitude: $0.longitude) }
        if line.count > 1 {
            addOverlay(MKPolyline(coordinates: line, count: line.count), level: .aboveRoads)
        }
        points = line
        if let destination = map.destination {
            let pin = MKPointAnnotation()
            pin.coordinate = CLLocationCoordinate2D(latitude: destination.latitude, longitude: destination.longitude)
            pin.title = destination.name
            addAnnotation(pin)
            points.append(pin.coordinate)
        }
        nearUser = nil
        fit()
    }

    func userLocated(_ location: CLLocation) {
        // Fitted once: following every fix would keep the still map moving.
        guard nearUser == nil else { return }
        let near = points.contains {
            CLLocation(latitude: $0.latitude, longitude: $0.longitude).distance(from: location) < Self.nearMeters
        }
        guard near else { return }
        nearUser = location.coordinate
        fit()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        if bounds.size != fittedSize { fit() }
    }

    override func traitCollectionDidChange(_ previous: UITraitCollection?) {
        super.traitCollectionDidChange(previous)
        // The line's colour follows light and dark.
        if traitCollection.hasDifferentColorAppearance(comparedTo: previous) {
            overlays.forEach { renderer(for: $0)?.setNeedsDisplay() }
        }
    }

    private func fit() {
        guard bounds.width > 0, bounds.height > 0 else { return }
        let all = points + [nearUser].compactMap { $0 }
        guard let first = all.first else { return }
        fittedSize = bounds.size
        let rect = all.dropFirst().reduce(MKMapRect(origin: MKMapPoint(first), size: MKMapSize())) { rect, point in
            rect.union(MKMapRect(origin: MKMapPoint(point), size: MKMapSize()))
        }
        if rect.size.width == 0 && rect.size.height == 0 {
            setRegion(MKCoordinateRegion(center: first, latitudinalMeters: Self.singlePointMeters, longitudinalMeters: Self.singlePointMeters), animated: false)
        } else {
            // Room above for the pin's head and below for its name.
            setVisibleMapRect(rect, edgePadding: UIEdgeInsets(top: 44, left: 24, bottom: 32, right: 24), animated: false)
        }
    }
}
