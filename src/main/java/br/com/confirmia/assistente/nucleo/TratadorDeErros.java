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
	ResponseEntity<Map<String, String>> tratar(HttpRequestMethodNotSupportedException erro) {
		var resposta = ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).contentType(MediaType.APPLICATION_JSON);
		var permitidos = erro.getSupportedHttpMethods();
		if (permitidos != null && !permitidos.isEmpty()) {
			resposta.allow(permitidos.toArray(new HttpMethod[0]));
		}
		return resposta.body(Map.of("detail", "Method Not Allowed"));
	}

	/** 422 de corpo e de caminho no formato do pydantic v2 (D3): a lista de itens, sem o campo `url`. */
	@ExceptionHandler(ErroDeValidacao.class)
	ResponseEntity<Map<String, List<Map<String, Object>>>> tratar(ErroDeValidacao erro) {
		var itens = new ArrayList<Map<String, Object>>();
		for (ErroDeCampo e : erro.erros()) {
			var item = new LinkedHashMap<String, Object>();
			item.put("type", e.tipo());
			item.put("loc", e.loc());
			item.put("msg", e.msg());
			item.put("input", e.entrada());
			if (e.ctx() != null) {
				item.put("ctx", e.ctx());
			}
			itens.add(item);
		}
		return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("detail", itens));
	}
}
