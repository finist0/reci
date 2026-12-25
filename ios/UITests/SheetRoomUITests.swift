import XCTest

// formRoom (UI.swift) on the frames of «Мои колоды» as the runs of the CI had them. No app is launched.
final class SheetRoomUITests: XCTestCase {
    private let pad = CGRect(x: 0, y: 0, width: 1032, height: 1376)
    private let form = CGRect(x: 226, y: 368, width: 580, height: 640)

    // iPad Pro 13, run 51628586858: the tap on «Сохранить колоду» went to the dimmed page.
    func testARowAtTheEdgeOfASheetIsNotInItsRoom() throws {
        let bar = CGRect(x: 226, y: 368, width: 580, height: 56)
        let room = try XCTUnwrap(formRoom(form, bars: [bar], window: pad))
        XCTAssertEqual(room, CGRect(x: 226, y: 424, width: 580, height: 584))
        XCTAssertFalse(room.contains(CGRect(x: 242, y: 1003.5, width: 548, height: 44)))
        XCTAssertTrue(room.contains(CGRect(x: 242, y: 733, width: 548, height: 44)))
    }

    func testTheRoomBeginsUnderTheBarOfTheSheetAlone() throws {
        let large = CGRect(x: 226, y: 368, width: 580, height: 108)
        let ofThePage = CGRect(x: 0, y: 24, width: 1032, height: 50)
        XCTAssertEqual(formRoom(form, bars: [ofThePage, large], window: pad)?.minY, 476)
        XCTAssertEqual(formRoom(form, bars: [ofThePage], window: pad), form)
    }

    // iPhone 16, run 51829092376: the tap on «Название списка» went to the title over the form.
    func testARowScrolledUnderTheTitleOfAPhoneIsNotInTheRoomOfItsForm() throws {
        let phone = CGRect(x: 0, y: 0, width: 393, height: 852), form = CGRect(x: 0, y: 135, width: 393, height: 717)
        let room = try XCTUnwrap(formRoom(form, bars: [], window: phone))
        XCTAssertEqual(room, form)
        XCTAssertFalse(room.contains(CGRect(x: 20, y: 55.3, width: 353, height: 80)))
        // Shorter by the keyboard.
        let short = CGRect(x: 0, y: 135, width: 393, height: 381)
        XCTAssertEqual(formRoom(short, bars: [], window: phone), short)
    }

    func testAListDownToTheBottomOfAnIPadHasNone() {
        XCTAssertNil(formRoom(CGRect(x: 125, y: 200, width: 782, height: 1176), bars: [], window: pad))
    }
}
