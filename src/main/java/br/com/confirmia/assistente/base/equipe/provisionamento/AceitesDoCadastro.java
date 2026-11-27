package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.termos.DocumentosVigentes;
import tools.jackson.databind.json.JsonMapper;

/**
 * Os aceites do cadastro (spec C, C2, D8): {@code termos-de-uso} e {@code privacidade}, na versão vigente, uma vez cada. Quem aceita é <b>quem abre o link de verificação</b> (e escolhe a
 * senha): quem só digitou o e-mail no cadastro nunca aceitou nada em nome de ninguém. O aceite é gravado com o IP e o momento da verificação.
 */
@Component
public class AceitesDoCadastro {

	/** Os documentos que se aceitam no cadastro (D8): o resto vem no envio do formulário de ativação. */
	public static final List<String> DOCUMENTOS = List.of("termos-de-uso", "privacidade");
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/** Um documento que a pessoa marcou como aceito. */
	public record AceiteDoPedido(String documento, String versao) {
	}

	private final DocumentosVigentes termos;

	AceitesDoCadastro(DocumentosVigentes termos) {
		this.termos = termos;
	}

	/** O JSON dos aceites com o hash do texto vigente e o momento; {@code 422} se faltar documento, a versão não for a vigente ou algum se repetir. */
	String conferirEmJson(List<AceiteDoPedido> pedidos, OffsetDateTime momento) {
		var vistos = new HashSet<String>();
		var resultado = new ArrayList<Map<String, String>>();
		for (AceiteDoPedido pedido : pedidos) {
			var vigente = termos.vigente(pedido.documento());
			if (!DOCUMENTOS.contains(pedido.documento()) || vigente.isEmpty() || !vigente.get().versao().equals(pedido.versao())
					|| !vistos.add(pedido.documento())) {
				throw new ErroHttp(422, "Os aceites do cadastro são " + String.join(" e ", DOCUMENTOS) + ", na versão vigente, uma vez cada");
			}
			var item = new LinkedHashMap<String, String>();
			item.put("documento", pedido.documento());
			item.put("versao", pedido.versao());
			item.put("sha256", vigente.get().sha256());
			item.put("aceito_em", momento.toString());
			resultado.add(item);
		}
		if (!vistos.containsAll(DOCUMENTOS)) {
			throw new ErroHttp(422, "Aceite os " + String.join(" e ", DOCUMENTOS) + " para criar a conta");
		}
		return JSON.writeValueAsString(resultado);
	}
}
