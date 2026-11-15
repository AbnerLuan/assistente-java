package br.com.confirmia.assistente.nucleo;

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
	ResponseEntity<Map<String, String>> tratar(HttpRequestMethodNotSupportedException erro) {
		var resposta = ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).contentType(MediaType.APPLICATION_JSON);
		var permitidos = erro.getSupportedHttpMethods();
		if (permitidos != null && !permitidos.isEmpty()) {
			resposta.allow(permitidos.toArray(new HttpMethod[0]));
		}
		return resposta.body(Map.of("detail", "Method Not Allowed"));
	}
}
