package br.com.confirmia.assistente.atendimento.memoria;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import br.com.confirmia.assistente.numeros.NumerosDoPerfil;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * "Lembrar dos contatos" de um número (spec M, M2): a opção por número e a chave geral (para o painel saber se mostra a seção). Por {@code numero_id} (garantia 2); o cliente só
 * enxerga os números dele (RLS). Ligar exige a chave geral (404 se desligada); desligar vale sempre e para a extração e o bloco na hora.
 */
@RestController
@NoPerfilAtendimento
class MemoriaDoNumeroController {

	private static final String ROTA = "/api/atendimento/numeros/{numero_id}/memoria";
	private static final long MAIOR_ID = Long.MAX_VALUE;

	private final MemoriaDoContato memoria;
	private final NumerosDoPerfil doPerfil;

	MemoriaDoNumeroController(MemoriaDoContato memoria, NumerosDoPerfil doPerfil) {
		this.memoria = memoria;
		this.doPerfil = doPerfil;
	}

	private Map<String, Object> saida(long numeroId) {
		var s = new LinkedHashMap<String, Object>();
		s.put("numero_id", numeroId);
		s.put("chave_ativa", memoria.chaveAtiva());
		s.put("lembrar", memoria.lembrarDoNumero(numeroId));
		return s;
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = "cliente_config", nivel = "ver")
	Map<String, Object> ver(@PathVariable("numero_id") String idBruto) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "numero_id", idBruto, 1, MAIOR_ID);
		erros.lancarSeHouver();
		doPerfil.numeroExistente(id);
		return saida(id);
	}

	@PutMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = "cliente_config", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> definir(@PathVariable("numero_id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "numero_id", idBruto, 1, MAIOR_ID);
		JsonNode corpo = Pydantic.objeto(erros, Pydantic.loc("body"), Pydantic.corpoJson(requisicao, erros));
		Boolean lembrar = null;
		if (corpo != null) {
			Pydantic.extraProibido(erros, Pydantic.loc("body"), corpo, Set.of("lembrar"));
			if (!corpo.has("lembrar")) {
				Pydantic.faltando(erros, Pydantic.loc("body", "lembrar"));
			}
			else {
				lembrar = Pydantic.booleano(erros, Pydantic.loc("body", "lembrar"), corpo.get("lembrar"));
			}
		}
		erros.lancarSeHouver();
		doPerfil.numeroExistente(id);
		try {
			memoria.definirLembrar(id, Boolean.TRUE.equals(lembrar));
		}
		catch (MemoriaDoContato.Desligada desligada) {
			throw new ErroHttp(404, MemoriaDoContato.DESLIGADA);
		}
		return saida(id);
	}
}
