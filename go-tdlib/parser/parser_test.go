package parser

import (
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync/atomic"
	"testing"

	"golang.org/x/net/html"
)

func TestExtractMessagesBigVideo(t *testing.T) {
	const page = `<div class="tgme_widget_message_wrap">
	  <div class="tgme_widget_message" data-post="durov/552">
	    <a class="tgme_widget_message_video_player not_supported js-message_video_player" href="https://t.me/durov/552">
	      <i class="tgme_widget_message_video_thumb" style="background-image:url('https://cdn.example/thumb.jpg')"></i>
	      <div class="tgme_widget_message_video_wrap"></div>
	      <div class="message_video_play"></div>
	      <time class="message_video_duration">1:15</time>
	      <div class="message_media_not_supported_wrap">
	        <div class="message_media_not_supported">
	          <div class="message_media_not_supported_label">Media is too big</div>
	          <span class="message_media_view_in_telegram">VIEW IN TELEGRAM</span>
	        </div>
	      </div>
	    </a>
	    <a class="tgme_widget_message_date" href="https://t.me/durov/552"><time datetime="2020-01-01T00:00:00Z"></time></a>
	  </div>
	</div>`
	doc, err := html.Parse(strings.NewReader(page))
	if err != nil {
		t.Fatal(err)
	}
	messages := extractMessages(doc)
	if len(messages) != 1 || len(messages[0].Media) != 1 {
		t.Fatalf("expected one message with one attachment, got %#v", messages)
	}
	want := (Media{Type: "video", ThumbURL: "https://cdn.example/thumb.jpg", Duration: "1:15", NotSupported: true})
	if got := messages[0].Media[0]; got != want {
		t.Errorf("attachment = %#v, want %#v", got, want)
	}
}

func TestExtractMessagesPlayableVideo(t *testing.T) {
	const page = `<div class="tgme_widget_message_wrap">
	  <div class="tgme_widget_message" data-post="telegram/441">
	    <a class="tgme_widget_message_video_player js-message_video_player" href="https://t.me/telegram/441">
	      <i class="tgme_widget_message_video_thumb" style="background-image:url('https://cdn.example/thumb.jpg')"></i>
	      <div class="tgme_widget_message_video_wrap"><video src="https://cdn.example/video.mp4" class="tgme_widget_message_video"></video></div>
	      <time class="message_video_duration">0:06</time>
	    </a>
	    <a class="tgme_widget_message_date" href="https://t.me/telegram/441"><time datetime="2020-01-01T00:00:00Z"></time></a>
	  </div>
	</div>`
	doc, err := html.Parse(strings.NewReader(page))
	if err != nil {
		t.Fatal(err)
	}
	messages := extractMessages(doc)
	if len(messages) != 1 || len(messages[0].Media) != 1 {
		t.Fatalf("expected one message with one attachment, got %#v", messages)
	}
	want := (Media{Type: "video", URL: "https://cdn.example/video.mp4", ThumbURL: "https://cdn.example/thumb.jpg", Duration: "0:06"})
	if got := messages[0].Media[0]; got != want {
		t.Errorf("attachment = %#v, want %#v", got, want)
	}
}

func TestExtractMessagesPlayableVideoProtocolRelativeURL(t *testing.T) {
	const page = `<div class="tgme_widget_message_wrap">
	  <div class="tgme_widget_message" data-post="telegram/442">
	    <a class="tgme_widget_message_video_player js-message_video_player" href="https://t.me/telegram/442">
	      <i class="tgme_widget_message_video_thumb" style="background-image:url('https://cdn.example/thumb.jpg')"></i>
	      <div class="tgme_widget_message_video_wrap"><video src="//cdn.example/video.mp4" class="tgme_widget_message_video"></video></div>
	      <time class="message_video_duration">0:06</time>
	    </a>
	    <a class="tgme_widget_message_date" href="https://t.me/telegram/442"><time datetime="2020-01-01T00:00:00Z"></time></a>
	  </div>
	</div>`
	doc, err := html.Parse(strings.NewReader(page))
	if err != nil {
		t.Fatal(err)
	}
	messages := extractMessages(doc)
	if len(messages) != 1 || len(messages[0].Media) != 1 {
		t.Fatalf("expected one message with one attachment, got %#v", messages)
	}
	want := (Media{Type: "video", URL: "https://cdn.example/video.mp4", ThumbURL: "https://cdn.example/thumb.jpg", Duration: "0:06"})
	if got := messages[0].Media[0]; got != want {
		t.Errorf("attachment = %#v, want %#v", got, want)
	}
}

func TestExtractMessagesReplyUsesPostText(t *testing.T) {
	const page = `<div class="tgme_widget_message_wrap">
	  <div class="tgme_widget_message" data-post="durov/558">
	    <a class="tgme_widget_message_reply user-color-12" href="https://t.me/durov/557">
	      <div class="tgme_widget_message_author"><span class="tgme_widget_message_author_name">Pavel Durov</span></div>
	      <div class="tgme_widget_message_text js-message_reply_text">quoted comment text</div>
	    </a>
	    <div class="tgme_widget_message_text js-message_text">actual post text</div>
	    <a class="tgme_widget_message_photo_wrap" href="https://t.me/durov/558" style="background-image:url('https://cdn.example/post.jpg')"></a>
	    <a class="tgme_widget_message_date" href="https://t.me/durov/558"><time datetime="2020-01-01T00:00:00Z"></time></a>
	  </div>
	</div>`
	doc, err := html.Parse(strings.NewReader(page))
	if err != nil {
		t.Fatal(err)
	}
	messages := extractMessages(doc)
	if len(messages) != 1 {
		t.Fatalf("expected one message, got %#v", messages)
	}
	if messages[0].Text != "actual post text" {
		t.Errorf("text = %q, want actual post text", messages[0].Text)
	}
	if len(messages[0].Media) != 1 || messages[0].Media[0].URL != "https://t.me/durov/558" {
		t.Errorf("media = %#v, want only the post photo", messages[0].Media)
	}
}

func TestExtractMessagesReplyPreview(t *testing.T) {
	const page = `<div class="tgme_widget_message_wrap">
	  <div class="tgme_widget_message" data-post="testmsgchnl/36">
	    <a class="tgme_widget_message_reply user-color-default" href="https://t.me/testmsgchnl/35">
	      <div class="tgme_widget_message_author accent_color">
	        <span class="tgme_widget_message_author_name" dir="auto">Test</span>
	      </div>
	      <div class="tgme_widget_message_text js-message_reply_text" dir="auto">Test1</div>
	    </a>
	    <div class="tgme_widget_message_text js-message_text">Reply text</div>
	    <a class="tgme_widget_message_date" href="https://t.me/testmsgchnl/36"><time datetime="2020-01-01T00:00:00Z"></time></a>
	  </div>
	</div>`
	doc, err := html.Parse(strings.NewReader(page))
	if err != nil {
		t.Fatal(err)
	}
	messages := extractMessages(doc)
	if len(messages) != 1 {
		t.Fatalf("expected one message, got %#v", messages)
	}
	if messages[0].Text != "Reply text" {
		t.Errorf("text = %q, want Reply text", messages[0].Text)
	}
	want := &Reply{
		Channel:   "testmsgchnl",
		MessageID: 35,
		Author:    "Test",
		Text:      "Test1",
		URL:       "https://t.me/testmsgchnl/35",
	}
	if messages[0].Reply == nil || *messages[0].Reply != *want {
		t.Errorf("reply = %#v, want %#v", messages[0].Reply, want)
	}
}

func TestExtractMessagesForwardedFrom(t *testing.T) {
	const page = `<div class="tgme_widget_message_wrap">
	  <div class="tgme_widget_message" data-post="testmsgchnl/37">
	    <div class="tgme_widget_message_forwarded_from accent_color">Forwarded from&nbsp;<a class="tgme_widget_message_forwarded_from_name" href="https://t.me/telegram/459"><span dir="auto">Telegram News</span></a></div>
	    <div class="tgme_widget_message_text js-message_text">Forwarded text</div>
	    <a class="tgme_widget_message_date" href="https://t.me/testmsgchnl/37"><time datetime="2020-01-01T00:00:00Z"></time></a>
	  </div>
	</div>`
	doc, err := html.Parse(strings.NewReader(page))
	if err != nil {
		t.Fatal(err)
	}
	messages := extractMessages(doc)
	if len(messages) != 1 {
		t.Fatalf("expected one message, got %#v", messages)
	}
	if messages[0].Text != "Forwarded text" {
		t.Errorf("text = %q, want Forwarded text", messages[0].Text)
	}
	want := &Forward{
		Name:      "Telegram News",
		Channel:   "telegram",
		MessageID: 459,
		URL:       "https://t.me/telegram/459",
	}
	if messages[0].Forward == nil || *messages[0].Forward != *want {
		t.Errorf("forward = %#v, want %#v", messages[0].Forward, want)
	}
}

func TestExtractMessagesSkipsServiceMessages(t *testing.T) {
	const page = `<div class="tgme_widget_message_wrap">
	  <div class="tgme_widget_message service_message" data-post="chat/1">
	    <div class="tgme_widget_message_text js-message_text">Channel created</div>
	  </div>
	</div>
	<div class="tgme_widget_message_wrap">
	  <div class="tgme_widget_message" data-post="chat/2">
	    <div class="tgme_widget_message_text js-message_text">Real post</div>
	  </div>
	</div>`
	doc, err := html.Parse(strings.NewReader(page))
	if err != nil {
		t.Fatal(err)
	}
	messages := extractMessages(doc)
	if len(messages) != 1 {
		t.Fatalf("expected one message, got %#v", messages)
	}
	if messages[0].Text != "Real post" {
		t.Errorf("text = %q, want Real post", messages[0].Text)
	}
}

func TestExtractMessagesPostNotSupported(t *testing.T) {
	const page = `<div class="tgme_widget_message_wrap">
	  <div class="tgme_widget_message" data-post="testmsgchnl/48">
	    <div class="message_media_not_supported_wrap">
	      <div class="message_media_not_supported_label">Please open Telegram to view this post</div>
	    </div>
	    <a class="tgme_widget_message_date" href="https://t.me/testmsgchnl/48"><time datetime="2020-01-01T00:00:00Z"></time></a>
	  </div>
	</div>`
	doc, err := html.Parse(strings.NewReader(page))
	if err != nil {
		t.Fatal(err)
	}
	messages := extractMessages(doc)
	if len(messages) != 1 {
		t.Fatalf("expected one message, got %#v", messages)
	}
	if !messages[0].NotSupported {
		t.Errorf("NotSupported = false, want true")
	}
}

func TestExtractMessagesRoundVideo(t *testing.T) {
	const page = `<div class="tgme_widget_message_wrap">
	  <div class="tgme_widget_message roundvideo_media" data-post="testmsgchnl/47">
	    <div class="tgme_widget_message_roundvideo_player js-message_roundvideo_player">
	      <div class="tgme_widget_message_roundvideo_wrap">
	        <i class="tgme_widget_message_roundvideo_thumb" style="background-image:url('https://cdn.example/round.jpg')"></i>
	        <video class="tgme_widget_message_roundvideo js-message_roundvideo" src="https://cdn.example/round.mp4"></video>
	      </div>
	      <time class="tgme_widget_message_roundvideo_duration">0:02</time>
	    </div>
	    <a class="tgme_widget_message_date" href="https://t.me/testmsgchnl/47"><time datetime="2020-01-01T00:00:00Z"></time></a>
	  </div>
	</div>`
	doc, err := html.Parse(strings.NewReader(page))
	if err != nil {
		t.Fatal(err)
	}
	messages := extractMessages(doc)
	if len(messages) != 1 || len(messages[0].Media) != 1 {
		t.Fatalf("expected one message with one attachment, got %#v", messages)
	}
	want := Media{
		Type:     "video",
		URL:      "https://cdn.example/round.mp4",
		ThumbURL: "https://cdn.example/round.jpg",
		Duration: "0:02",
	}
	if got := messages[0].Media[0]; got != want {
		t.Errorf("attachment = %#v, want %#v", got, want)
	}
}

func TestExtractMessagesDocument(t *testing.T) {
	const page = `<div class="tgme_widget_message_wrap">
	  <div class="tgme_widget_message" data-post="Ielts/39">
	    <a class="tgme_widget_message_document_wrap" href="https://t.me/Ielts/39">
	      <div class="tgme_widget_message_document_icon accent_bg"></div>
	      <div class="tgme_widget_message_document">
	        <div class="tgme_widget_message_document_title accent_color">example.pdf</div>
	        <div class="tgme_widget_message_document_extra">7 MB</div>
	      </div>
	    </a>
	    <a class="tgme_widget_message_date" href="https://t.me/Ielts/39"><time datetime="2020-01-01T00:00:00Z"></time></a>
	  </div>
	</div>`
	doc, err := html.Parse(strings.NewReader(page))
	if err != nil {
		t.Fatal(err)
	}
	messages := extractMessages(doc)
	if len(messages) != 1 || len(messages[0].Media) != 1 {
		t.Fatalf("expected one message with one attachment, got %#v", messages)
	}
	want := (Media{Type: "file", URL: "https://t.me/Ielts/39", Title: "example.pdf", Desc: "7 MB"})
	if got := messages[0].Media[0]; got != want {
		t.Errorf("attachment = %#v, want %#v", got, want)
	}
}

func TestParseResultUntilStopsAtKnownMessage(t *testing.T) {
	pages := map[string]string{
		"":   testPage("30", "29", "29"),
		"29": testPage("28", "27", "27"),
		"27": testPage("26", "25", ""),
	}

	var requests int32

	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		atomic.AddInt32(&requests, 1)
		page, ok := pages[r.URL.Query().Get("before")]
		if !ok {
			http.NotFound(w, r)
			return
		}
		io.WriteString(w, page)
	}))
	defer server.Close()

	oldClient := httpClient
	httpClient = server.Client()
	defer func() { httpClient = oldClient }()

	result, err := ParseWithInfoUntil(server.URL, 27, 0)
	if err != nil {
		t.Fatal(err)
	}
	if got := atomic.LoadInt32(&requests); got != 2 {
		t.Errorf("requests = %d, want 2", got)
	}
	if len(result.Messages) != 4 {
		t.Errorf("messages = %d, want 4", len(result.Messages))
	}
}

func TestParseResultUntilHonorsPageLimit(t *testing.T) {
	pages := map[string]string{
		"":   testPage("30", "29", "29"),
		"29": testPage("28", "27", "27"),
	}

	var requests int32

	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		atomic.AddInt32(&requests, 1)
		page, ok := pages[r.URL.Query().Get("before")]
		if !ok {
			http.NotFound(w, r)
			return
		}
		io.WriteString(w, page)
	}))
	defer server.Close()

	oldClient := httpClient
	httpClient = server.Client()
	defer func() { httpClient = oldClient }()

	result, err := ParseWithInfoUntil(server.URL, 0, 1)
	if err != nil {
		t.Fatal(err)
	}
	if got := atomic.LoadInt32(&requests); got != 1 {
		t.Errorf("requests = %d, want 1", got)
	}
	if len(result.Messages) != 2 {
		t.Errorf("messages = %d, want 2", len(result.Messages))
	}
}

func testPage(firstID string, secondID string, before string) string {
	more := ""
	if before != "" {
		more = `<a class="tme_messages_more" data-before="` + before + `"></a>`
	}

	return `<div class="tgme_widget_message_wrap">
	  <div class="tgme_widget_message" data-post="test/` + firstID + `">
	    <div class="tgme_widget_message_text js-message_text">first</div>
	  </div>
	</div>
	<div class="tgme_widget_message_wrap">
	  <div class="tgme_widget_message" data-post="test/` + secondID + `">
	    <div class="tgme_widget_message_text js-message_text">second</div>
	  </div>
	</div>` + more
}

func TestExtractMessagesInlineLinks(t *testing.T) {
	const page = `<div class="tgme_widget_message_wrap">
	  <div class="tgme_widget_message" data-post="telegram/455">
	    <div class="tgme_widget_message_text js-message_text">🏆 See <a href="https://example.com/a" target="_blank">this link</a> and <a href="https://t.me/telegram/455">1</a>.</div>
	    <a class="tgme_widget_message_date" href="https://t.me/telegram/455"><time datetime="2020-01-01T00:00:00Z"></time></a>
	  </div>
	</div>`
	doc, err := html.Parse(strings.NewReader(page))
	if err != nil {
		t.Fatal(err)
	}
	messages := extractMessages(doc)
	if len(messages) != 1 {
		t.Fatalf("expected one message, got %#v", messages)
	}

	message := messages[0]
	if message.Text != "🏆 See this link and 1." {
		t.Errorf("text = %q", message.Text)
	}

	want := []TextLink{
		{Start: 7, Length: 9, URL: "https://example.com/a"},
		{Start: 21, Length: 1, URL: "https://t.me/telegram/455"},
	}
	if len(message.Links) != len(want) {
		t.Fatalf("links = %#v, want %#v", message.Links, want)
	}
	for i := range want {
		if message.Links[i] != want[i] {
			t.Errorf("link %d = %#v, want %#v", i, message.Links[i], want[i])
		}
	}
}

func TestGetTextWithLinksPreservesFormatting(t *testing.T) {
	const page = `<div class="tgme_widget_message_text js-message_text"><b>Bold</b> <i>Italic</i> <u>Underline</u> <s>Strike</s> <code>code</code> <pre><code class="language-go">block</code></pre> <blockquote>quote</blockquote> <tg-spoiler>secret</tg-spoiler> <span class="tg-spoiler">hidden</span></div>`
	doc, err := html.Parse(strings.NewReader(page))
	if err != nil {
		t.Fatal(err)
	}

	text, links, formatting := getTextWithLinks(doc)
	if text != "Bold Italic Underline Strike code block quote secret hidden" {
		t.Errorf("text = %q", text)
	}
	if len(links) != 0 {
		t.Fatalf("links = %#v, want none", links)
	}

	want := []TextStyle{
		{Start: 0, Length: 4, Type: "bold"},
		{Start: 5, Length: 6, Type: "italic"},
		{Start: 12, Length: 9, Type: "underline"},
		{Start: 22, Length: 6, Type: "strikethrough"},
		{Start: 29, Length: 4, Type: "code"},
		{Start: 34, Length: 5, Type: "pre"},
		{Start: 40, Length: 5, Type: "blockquote"},
		{Start: 46, Length: 6, Type: "spoiler"},
		{Start: 53, Length: 6, Type: "spoiler"},
	}
	if len(formatting) != len(want) {
		t.Fatalf("formatting = %#v, want %#v", formatting, want)
	}
	for i := range want {
		if formatting[i] != want[i] {
			t.Errorf("formatting %d = %#v, want %#v", i, formatting[i], want[i])
		}
	}
}

func TestGetTextWithLinksPreservesNestedFormattingAndLinks(t *testing.T) {
	const page = `<div class="tgme_widget_message_text js-message_text"><b>bold <i>both</i></b> <a href="https://example.com"><u>link</u></a></div>`
	doc, err := html.Parse(strings.NewReader(page))
	if err != nil {
		t.Fatal(err)
	}

	text, links, formatting := getTextWithLinks(doc)
	if text != "bold both link" {
		t.Errorf("text = %q", text)
	}
	if len(links) != 1 || links[0] != (TextLink{Start: 10, Length: 4, URL: "https://example.com"}) {
		t.Fatalf("links = %#v", links)
	}

	want := []TextStyle{
		{Start: 5, Length: 4, Type: "italic"},
		{Start: 0, Length: 9, Type: "bold"},
		{Start: 10, Length: 4, Type: "underline"},
	}
	if len(formatting) != len(want) {
		t.Fatalf("formatting = %#v, want %#v", formatting, want)
	}
	for i := range want {
		if formatting[i] != want[i] {
			t.Errorf("formatting %d = %#v, want %#v", i, formatting[i], want[i])
		}
	}
}

func TestGetTextWithLinksEmojiWrapperKeepsOnlySymbol(t *testing.T) {
	const page = `<div class="tgme_widget_message_text js-message_text"><i class="emoji" style="background-image:url('//telegram.org/img/emoji/40/F09F92AC.png')"><b>💬</b></i><b>Real</b> <a href="https://example.com">link</a></div>`
	doc, err := html.Parse(strings.NewReader(page))
	if err != nil {
		t.Fatal(err)
	}

	text, links, formatting := getTextWithLinks(doc)
	if text != "💬Real link" {
		t.Errorf("text = %q", text)
	}
	if len(links) != 1 || links[0] != (TextLink{Start: 7, Length: 4, URL: "https://example.com"}) {
		t.Fatalf("links = %#v", links)
	}
	if len(formatting) != 1 || formatting[0] != (TextStyle{Start: 2, Length: 4, Type: "bold"}) {
		t.Fatalf("formatting = %#v", formatting)
	}
}

func TestGetTextWithLinksPreservesLineBreaks(t *testing.T) {
	const page = `<div class="tgme_widget_message_text js-message_text">
	  Paragraph 1.<br><br>Paragraph 2.<br><a href="https://example.com">link</a>
	</div>`
	doc, err := html.Parse(strings.NewReader(page))
	if err != nil {
		t.Fatal(err)
	}

	text, links, _ := getTextWithLinks(doc)
	if text != "Paragraph 1.\n\nParagraph 2.\nlink" {
		t.Errorf("text = %q", text)
	}
	if len(links) != 1 {
		t.Fatalf("links = %#v", links)
	}
	want := (TextLink{Start: 27, Length: 4, URL: "https://example.com"})
	if links[0] != want {
		t.Errorf("link = %#v, want %#v", links[0], want)
	}
}

func TestGetTextWithLinksTrimsWhitespace(t *testing.T) {
	const page = `<div class="tgme_widget_message_text js-message_text">
	  A <a href="https://example.com">B</a>
	</div>`
	doc, err := html.Parse(strings.NewReader(page))
	if err != nil {
		t.Fatal(err)
	}

	text, links, _ := getTextWithLinks(doc)
	if text != "A B" {
		t.Errorf("text = %q", text)
	}
	if len(links) != 1 {
		t.Fatalf("links = %#v", links)
	}
	want := (TextLink{Start: 2, Length: 1, URL: "https://example.com"})
	if links[0] != want {
		t.Errorf("link = %#v, want %#v", links[0], want)
	}
}
