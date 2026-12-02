package br.com.confirmia.assistente.agenda.api;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.ErrosDeValidacao;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Traduz os erros do módulo agenda nas rotas de configurar (spec AG2): a validação do modelo vira o 422 de hoje ({@code loc ["body", campo]}), o portão fechado e o que não existe viram
 * 404 "Not Found", o limite e a falha da sugestão viram 429 e 503 com o texto em {@code detail}. Restrito ao pacote {@code agenda.api}.
 */
@RestControllerAdvice(basePackages = "br.com.confirmia.assistente.agenda.api")
@NoPerfilAtendimento
class TratadorDosErrosDaAgenda {

	static final String PEDIU_5 = "Você já pediu 5 sugestões na última hora. Digite os serviços ou tente mais tarde.";
	static final String SEM_SUGESTAO = "Não deu para sugerir agora. Digite os serviços ou tente de novo.";

	@ExceptionHandler(ErrosDeValidacao.class)
	ResponseEntity<Map<String, List<Map<String, Object>>>> validacao(ErrosDeValidacao erro) {
		var itens = new ArrayList<Map<String, Object>>();
		erro.campos().forEach((campo, mensagem) -> {
			var item = new LinkedHashMap<String, Object>();
			item.put("loc", List.of("body", campo));
			item.put("msg", mensagem);
			itens.add(item);
		});
		return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).contentType(MediaType.APPLICATION_JSON).body(Map.of("detail", itens));
	}

	@ExceptionHandler(ErroDaAgenda.class)
	ResponseEntity<Map<String, Object>> agenda(ErroDaAgenda erro) {
		return switch (erro.codigo()) {
			case "agenda_desligada", "nao_encontrado" -> resposta(HttpStatus.NOT_FOUND, "Not Found");
			case "recurso_invalido" -> {
				var item = new LinkedHashMap<String, Object>();
				item.put("loc", List.of("body", "recurso_ids"));
				item.put("msg", "escolha só pessoas, salas ou aparelhos desta agenda");
				yield ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).contentType(MediaType.APPLICATION_JSON).body(Map.of("detail", List.of(item)));
			}
			case "sugestao_limite" -> resposta(HttpStatus.TOO_MANY_REQUESTS, PEDIU_5);
			case "sugestao_indisponivel" -> resposta(HttpStatus.SERVICE_UNAVAILABLE, SEM_SUGESTAO);
			default -> throw erro;
		};
	}

	private static ResponseEntity<Map<String, Object>> resposta(HttpStatus status, String detalhe) {
		return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(Map.of("detail", detalhe));
	}
}
