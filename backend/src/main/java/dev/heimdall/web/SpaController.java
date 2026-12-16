package dev.heimdall.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** The React UI's pages: each address loads index.html and the router shows the page. */
@Controller
class SpaController {

	@GetMapping({ "/", "/login", "/signup", "/consent", "/choose", "/apps", "/apps/{id}", "/account", "/connected", "/users",
			"/playground", "/playground/callback", "/integrate" })
	String index() {
		return "forward:/index.html";
	}
}
