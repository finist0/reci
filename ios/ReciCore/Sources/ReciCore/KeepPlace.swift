// The passes that put a row of a list back where it stood once other rows came in around it. A list
// measures a row only as it nears the screen, so the row is placed again after that. One that is not
// on the screen yet is scrolled to first, which on a slow phone may take a while: those passes are
// counted apart, or none would be left to place it.
public struct KeepPlace {
    public enum Step { case place, scroll, stop }

    private var places = 3, scrolls = 60

    public init() {}

    // seen: the row is on the screen; scrolling: the learner has begun to scroll since the first pass.
    public mutating func next(seen: Bool, scrolling: Bool) -> Step {
        if scrolling || (seen ? places : scrolls) == 0 { return .stop }
        if seen { places -= 1 } else { scrolls -= 1 }
        return seen ? .place : .scroll
    }
}
