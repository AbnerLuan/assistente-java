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
 * 404 "Not Found", o limite e a falha da sugestão viram 429 e 503 com o texto em {@code detail}. No calendário (AG3): a transição inválida é 409 com {@code codigo}, o horário que já passou é o 422 de
 * {@code body.inicio} e o horário ocupado é o 409 com os conflitos. Restrito ao pacote {@code agenda.api}.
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
			item.put("loc", locDoCampo(campo));
			item.put("msg", mensagem);
			itens.add(item);
		});
		return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).contentType(MediaType.APPLICATION_JSON).body(Map.of("detail", itens));
	}

	/** O campo do domínio no {@code loc} do 422: os do contato vão para {@code body.contato.*}, como a tela os lê (DAG3.7). */
	private static List<Object> locDoCampo(String campo) {
		return switch (campo) {
			case "contato_nome" -> List.of("body", "contato", "nome");
			case "contato_telefone" -> List.of("body", "contato", "telefone");
			default -> List.of("body", campo);
		};
	}

	@ExceptionHandler(ConflitoDeHorario.class)
	ResponseEntity<Map<String, Object>> horarioOcupado(ConflitoDeHorario erro) {
		return ResponseEntity.status(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_JSON).body(erro.corpo());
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
			case "transicao_invalida" -> {
				var corpo = new LinkedHashMap<String, Object>();
				corpo.put("detail", "Essa ação não vale para a situação atual do compromisso.");
				corpo.put("codigo", "transicao_invalida");
				yield ResponseEntity.status(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_JSON).body(corpo);
			}
			case "no_passado" -> {
				var item = new LinkedHashMap<String, Object>();
				item.put("loc", List.of("body", "inicio"));
				item.put("msg", "esse horário já passou: escolha um horário futuro");
				yield ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).contentType(MediaType.APPLICATION_JSON).body(Map.of("detail", List.of(item)));
			}
			case "horario_ocupado" ->
				ResponseEntity.status(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_JSON).body(ConflitoDeHorario.corpo(List.of(), List.of()));
			case "ja_na_lista" -> {
				var corpo = new LinkedHashMap<String, Object>();
				corpo.put("detail", "Essa pessoa já está na lista de espera deste serviço.");
				corpo.put("codigo", "ja_na_lista");
				yield ResponseEntity.status(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_JSON).body(corpo);
			}
			case "lista_de_espera_desligada" -> {
				var corpo = new LinkedHashMap<String, Object>();
				corpo.put("detail", "A lista de espera não está ligada nesta agenda.");
				corpo.put("codigo", "lista_de_espera_desligada");
				yield ResponseEntity.status(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_JSON).body(corpo);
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
