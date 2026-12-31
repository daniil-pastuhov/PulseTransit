import Shared
import SwiftUI

/// Edits when a saved destination's route is shown, as Android's DestinationScheduleEditor does.
/// Saving with "Always" on passes nil. Presented as a sheet: full height on iPhone (a medium
/// detent from iOS 16) and a form sheet on iPad, so it suits both without a separate layout.
struct DestinationScheduleView: View {
    let destination: StopPlace
    let onSave: (DestinationSchedule?) -> Void
    @Environment(\.dismiss) private var dismiss

    @State private var always: Bool
    @State private var days: Set<Int32>
    @State private var startMinute: Int32
    @State private var endMinute: Int32
    /// Save stays enabled; pressing it with no days says so at the day picker (T1).
    @State private var showDaysError = false

    init(destination: StopPlace, schedule: DestinationSchedule?, onSave: @escaping (DestinationSchedule?) -> Void) {
        self.destination = destination
        self.onSave = onSave
        _always = State(initialValue: schedule == nil)
        _days = State(initialValue: schedule.map { isoDays($0.isoDays) } ?? isoDays(DestinationSchedule.companion.WEEKDAYS))
        _startMinute = State(initialValue: schedule?.startMinute ?? 7 * 60)
        _endMinute = State(initialValue: schedule?.endMinute ?? 9 * 60)
    }

    private var edited: DestinationSchedule {
        DestinationSchedule(isoDays: Set(days.map { KotlinInt(value: $0) }), startMinute: startMinute, endMinute: endMinute)
    }

    var body: some View {
        NavigationView {
            Form {
                Section {
                    Picker(L("schedule_title"), selection: $always) {
                        Text(L("schedule_always")).tag(true)
                        Text(L("schedule_at_set_times")).tag(false)
                    }
                    .pickerStyle(.segmented)
                    .labelsHidden()
                } header: {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(destination.name).font(.pulse(.subheadline, weight: .semibold))
                        Text(L("schedule_hint")).font(.pulse(.footnote))
                    }
                    .textCase(nil)
                }
                if !always {
                    Section {
                        HStack {
                            presetButton("schedule_every_day", DestinationSchedule.companion.ALL_DAYS)
                            presetButton("schedule_weekdays", DestinationSchedule.companion.WEEKDAYS)
                            presetButton("schedule_weekend", DestinationSchedule.companion.WEEKEND)
                        }
                        // One row of seven equal cells, so the week reads as a week at any width.
                        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 4), count: 7), spacing: 4) {
                            ForEach(Array(1...7), id: \.self) { (day: Int) in
                                dayToggle(Int32(day))
                            }
                        }
                        .padding(.vertical, 4)
                        if showDaysError && days.isEmpty {
                            Label(L("schedule_no_days"), systemImage: "exclamationmark.circle")
                                .font(.pulse(.footnote))
                                .foregroundColor(Palette.error)
                        }
                    } header: {
                        Text(L("schedule_days")).textCase(nil)
                    }
                    Section {
                        DatePicker(L("schedule_from"), selection: timeBinding($startMinute, isEnd: false), displayedComponents: .hourAndMinute)
                            .environment(\.locale, .current24Hour)
                        // An end before the start is the next day, not an error, and the label says so.
                        DatePicker(selection: timeBinding($endMinute, isEnd: true), displayedComponents: .hourAndMinute) {
                            HStack(spacing: 4) {
                                Text(L("schedule_to"))
                                if edited.endsNextDay {
                                    Text(L("schedule_next_day")).font(.pulse(.footnote)).foregroundColor(Palette.primary)
                                }
                            }
                        }
                        .environment(\.locale, .current24Hour)
                    }
                }
                // What the choice comes to; nothing while no day is picked.
                if always || !days.isEmpty {
                    Section {
                        Label(L("schedule_shows", scheduleSummary(always ? nil : edited)), systemImage: "clock")
                            .font(.pulse(.subheadline))
                            .foregroundColor(Palette.primary)
                    }
                }
            }
            .navigationTitle(L("schedule_title"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(L("cancel")) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(L("save")) {
                        if !always && days.isEmpty {
                            showDaysError = true
                        } else {
                            onSave(always ? nil : edited)
                            dismiss()
                        }
                    }
                }
            }
        }
        .navigationViewStyle(.stack)
        .mediumDetent()
    }

    private func presetButton(_ key: String, _ preset: Set<KotlinInt>) -> some View {
        Button(L(key)) {
            days = isoDays(preset)
            showDaysError = false
        }
            .buttonStyle(.bordered)
            .font(.pulse(.footnote))
            .frame(maxWidth: .infinity)
    }

    private func dayToggle(_ day: Int32) -> some View {
        let selected = days.contains(day)
        return Button {
            if selected { days.remove(day) } else { days.insert(day) }
            showDaysError = false
        } label: {
            Text(shortDayName(day))
                .font(.pulse(.subheadline, weight: selected ? .semibold : .regular))
                .lineLimit(1)
                .minimumScaleFactor(0.7)
                .frame(maxWidth: .infinity, minHeight: 36)
                .background(RoundedRectangle(cornerRadius: 8).fill(selected ? Palette.primary : Palette.surfaceContainer))
                .foregroundColor(selected ? Palette.onPrimary : Palette.textPrimary)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    /// A time of day for the picker. Midnight as an end means "until the end of the day", which the
    /// schedule stores as 24:00.
    private func timeBinding(_ minute: Binding<Int32>, isEnd: Bool) -> Binding<Date> {
        Binding(
            get: { dateAt(minute: minute.wrappedValue) },
            set: { date in
                let parts = Calendar.current.dateComponents([.hour, .minute], from: date)
                let picked = Int32((parts.hour ?? 0) * 60 + (parts.minute ?? 0))
                minute.wrappedValue = isEnd && picked == 0 ? DestinationSchedule.companion.MINUTES_PER_DAY : picked
            }
        )
    }
}

private extension View {
    @ViewBuilder
    func mediumDetent() -> some View {
        if #available(iOS 16, *) {
            presentationDetents([.medium, .large])
        } else {
            self
        }
    }
}

private func isoDays(_ days: Set<KotlinInt>) -> Set<Int32> {
    Set(days.map { $0.int32Value })
}

/// The ISO day's short name in the user's language; ISO counts from Monday, Calendar from Sunday.
private func shortDayName(_ isoDay: Int32) -> String {
    Calendar.current.shortWeekdaySymbols[Int(isoDay) % 7]
}

private func dateAt(minute: Int32) -> Date {
    let wrapped = Int(minute) % Int(DestinationSchedule.companion.MINUTES_PER_DAY)
    return Calendar.current.date(bySettingHour: wrapped / 60, minute: wrapped % 60, second: 0, of: Date()) ?? Date()
}

/// 24 hours, whatever the device's clock, as every other time in the app.
private func timeText(_ minute: Int32) -> String {
    let formatter = DateFormatter()
    formatter.dateFormat = "HH:mm"
    return formatter.string(from: dateAt(minute: minute))
}

/// The schedule as one line, e.g. "Mon–Fri · 08:00–09:00", or "Always" when there is none.
func scheduleSummary(_ schedule: DestinationSchedule?) -> String {
    guard let schedule else { return L("schedule_always") }
    let days = schedule.isoDays == DestinationSchedule.companion.ALL_DAYS
        ? L("schedule_every_day")
        : schedule.daysText { shortDayName($0.int32Value) }
    let start = timeText(schedule.startMinute)
    let end = timeText(schedule.endMinute)
    if schedule.startMinute == 0 && schedule.endMinute == DestinationSchedule.companion.MINUTES_PER_DAY {
        return L("schedule_summary_all_day", days)
    }
    return L(schedule.endsNextDay ? "schedule_summary_next_day" : "schedule_summary", days, start, end)
}

extension Locale {
    /// The user's locale with a 24-hour clock, for time pickers.
    static var current24Hour: Locale {
        let id = Locale.current.identifier
        return Locale(identifier: id + (id.contains("@") ? ";" : "@") + "hours=h23")
    }
}
