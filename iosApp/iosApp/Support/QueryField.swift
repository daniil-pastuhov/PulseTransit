import SwiftUI

/// A search field that keeps its own text. Bound straight to the ViewModel's state, which comes back a
/// moment later, fast typing met its own older text and lost letters ("Ullevaal" became "Ullvaal").
/// `query` is only taken over when the ViewModel changes it by itself, as when it clears it.
struct QueryField: View {
    let title: String
    let query: String
    let onChange: (String) -> Void

    @State private var text: String
    /// What was typed and has not come back from the ViewModel yet, oldest first.
    @State private var sent: [String] = []

    init(title: String, query: String, onChange: @escaping (String) -> Void) {
        self.title = title
        self.query = query
        self.onChange = onChange
        _text = State(initialValue: query)
    }

    var body: some View {
        TextField(title, text: $text)
            .disableAutocorrection(true)
            .onChange(of: text) { typed in
                guard typed != (sent.last ?? query) else { return }
                // Typed and deleted again before any answer: none may come, as the state looks unchanged.
                if typed == query { sent = [] } else { sent.append(typed) }
                onChange(typed)
            }
            .onChange(of: query) { known in
                if let index = sent.lastIndex(of: known) {
                    // States can be skipped, never reordered: what was typed before it is answered too.
                    sent.removeFirst(index + 1)
                } else {
                    sent = []
                    text = known
                }
            }
    }
}
