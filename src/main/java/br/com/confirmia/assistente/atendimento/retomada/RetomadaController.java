package br.com.confirmia.assistente.atendimento.retomada;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import br.com.confirmia.assistente.numeros.NumerosDoPerfil;
import jakarta.servlet.http.HttpServletRequest;

/**
 * A retomada de um número, para a equipe (D8): {@code GET/PUT /api/atendimento/numeros/{numero_id}/retomada} (função {@code atendimento_config}). A
 * ordem das validações é a do resto da API: o 422 de caminho e corpo, o 404 (chave desligada ou número que não existe), depois as regras da D3.
 */
@RestController
@NoPerfilAtendimento
class RetomadaController {

	private static final String ROTA = "/api/atendimento/numeros/{numero_id}/retomada";

	private final ConfiguracaoDaRetomada configuracao;
	private final NumerosDoPerfil doPerfil;

	RetomadaController(ConfiguracaoDaRetomada configuracao, NumerosDoPerfil doPerfil) {
		this.configuracao = configuracao;
		this.doPerfil = doPerfil;
	}

	private static long idDoCaminho(String bruto) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "numero_id", bruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		return id;
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_config", nivel = "ver")
	Map<String, Object> obter(@PathVariable("numero_id") String idBruto) {
		long id = idDoCaminho(idBruto);
		configuracao.exigirAtiva();
		doPerfil.numeroExistente(id);
		return configuracao.ler(id);
	}

	@PutMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_config", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> gravar(@PathVariable("numero_id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "numero_id", idBruto, 1, Long.MAX_VALUE);
		var corpo = Pydantic.corpoJson(requisicao, erros);
		erros.lancarSeHouver();
		configuracao.exigirAtiva();
		doPerfil.numeroExistente(id);
		return configuracao.gravar(id, corpo);
	}
}
