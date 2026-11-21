package br.com.confirmia.assistente.nucleo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
class TratadorDeErros {

	@ExceptionHandler(ErroHttp.class)
	ResponseEntity<Map<String, String>> tratar(ErroHttp erro) {
		var resposta = ResponseEntity.status(erro.status()).contentType(MediaType.APPLICATION_JSON);
		erro.cabecalhos().forEach(resposta::header);
		return resposta.body(Map.of("detail", erro.getMessage()));
	}

	/** O FastAPI responde 405 com {"detail": "Method Not Allowed"} e o header Allow. */
	@ExceptionHandler(HttpRequestMethodNotSupportedException.class)
	ResponseEntity<String> tratar(HttpRequestMethodNotSupportedException erro) {
		var resposta = ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).contentType(MediaType.APPLICATION_JSON);
		var permitidos = erro.getSupportedHttpMethods();
		if (permitidos != null && !permitidos.isEmpty()) {
			resposta.allow(permitidos.toArray(new HttpMethod[0]));
		}
		// Texto, e não Map: com o Content-Length (o Starlette sempre manda; o Jackson em Map sairia em chunked)
		return resposta.body("{\"detail\":\"Method Not Allowed\"}");
	}

	/**
	 * 422 de corpo e de caminho como o handler erro_de_validacao do Python (main.py:235-244): cada item só com
	 * loc, msg e type, nessa ordem (sem input, ctx nem url), e sem surrogate solto em loc e msg.
	 */
	@ExceptionHandler(ErroDeValidacao.class)
	ResponseEntity<Map<String, List<Map<String, Object>>>> tratar(ErroDeValidacao erro) {
		var itens = new ArrayList<Map<String, Object>>();
		for (ErroDeCampo e : erro.erros()) {
			var item = new LinkedHashMap<String, Object>();
			item.put("loc", e.loc().stream().map(p -> p instanceof String texto ? semSurrogate(texto) : p).toList());
			item.put("msg", semSurrogate(e.msg()));
			item.put("type", e.tipo());
			itens.add(item);
		}
		return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("detail", itens));
	}

	/** O sem_surrogate do Python: surrogate solto vira barra-u-hex (backslashreplace). */
	static String semSurrogate(String texto) {
		var saida = new StringBuilder();
		for (int i = 0; i < texto.length(); i++) {
			char c = texto.charAt(i);
			if (Character.isHighSurrogate(c) && i + 1 < texto.length() && Character.isLowSurrogate(texto.charAt(i + 1))) {
				saida.append(c).append(texto.charAt(++i));
			}
			else if (Character.isSurrogate(c)) {
				saida.append(String.format("\\u%04x", (int) c));
			}
			else {
				saida.append(c);
			}
		}
		return saida.toString();
	}
}
