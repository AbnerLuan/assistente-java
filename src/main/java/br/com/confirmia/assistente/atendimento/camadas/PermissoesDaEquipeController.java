package br.com.confirmia.assistente.atendimento.camadas;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.cliente.PapelDaEquipe;
import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.PermissoesDaEquipe;
import br.com.confirmia.assistente.base.equipe.PermissoesDaEquipe.Membro;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * Quem da equipe pode publicar a IA (spec I2, CAI2.5): {@code GET /api/equipe/membros} lista os membros ativos com a permissão de hoje e
 * {@code PUT /api/equipe/membros/{id}/publicar-ia} liga ou desliga, sempre com motivo (a linha nova do histórico guarda quem e quando). Só o dono mexe ({@code 403 "administrador"}
 * aos demais, inclusive ao membro que tenta ligar a própria); a sessão de cliente recebe {@code 403 "master"}. O dono publica sempre: a chave dele não existe ({@code 422}).
 * Criar e editar membros segue pelo {@code deploy/vps/equipe.sh}.
 */
@RestController
@NoPerfilAtendimento
class PermissoesDaEquipeController {

	private static final String MEMBROS = "/api/equipe/membros";
	private static final int MAX_MOTIVO = 500;

	private final PermissoesDaEquipe permissoes;

	PermissoesDaEquipeController(PermissoesDaEquipe permissoes) {
		this.permissoes = permissoes;
	}

	private static SessaoDaEquipe dono(HttpServletRequest requisicao) {
		if (requisicao.getAttribute(Sessao.ATRIBUTO) instanceof Sessao sessao && sessao.equipe() != null) {
			if (sessao.equipe().papel() != PapelDaEquipe.DONO) {
				throw new ErroHttp(403, ConfiguracoesDaIa.ADMINISTRADOR);
			}
			return sessao.equipe();
		}
		throw new ErroHttp(403, CatalogoDePermissoes.MASTER);
	}

	private static Map<String, Object> saida(Membro m) {
		var s = new LinkedHashMap<String, Object>();
		s.put("id", m.id());
		s.put("login", m.login());
		s.put("nome", m.nome());
		s.put("papel", m.papel());
		s.put("publicar_ia", m.publicarIa());
		s.put("motivo", m.motivo());
		s.put("por", m.por());
		s.put("em", m.em());
		return s;
	}

	@GetMapping(MEMBROS)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	List<Map<String, Object>> listar(HttpServletRequest requisicao) {
		dono(requisicao);
		return permissoes.membros().stream().map(PermissoesDaEquipeController::saida).toList();
	}

	@PutMapping(MEMBROS + "/{id}/publicar-ia")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> publicarIa(@PathVariable("id") String id, HttpServletRequest requisicao) {
		var quem = dono(requisicao);
		var erros = new Erros();
		Long alvo = Pydantic.inteiroDoCaminho(erros, "id", id, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		JsonNode lido = Pydantic.corpoJson(requisicao, erros);
		erros.lancarSeHouver();
		JsonNode corpo = Pydantic.objeto(erros, Pydantic.loc("body"), lido);
		erros.lancarSeHouver();
		JsonNode ligada = corpo.get("ligada");
		if (ligada == null || !ligada.isBoolean()) {
			throw new ErroHttp(422, "ligada_invalida");
		}
		JsonNode motivo = corpo.get("motivo");
		if (motivo == null || motivo.isNull() || !motivo.isString() || motivo.asString().isBlank()) {
			throw new ErroHttp(422, "motivo_obrigatorio");
		}
		String limpo = motivo.asString().strip();
		if (limpo.length() < 3 || limpo.length() > MAX_MOTIVO) {
			throw new ErroHttp(422, "motivo_invalido");
		}
		Membro membro = permissoes.membro(alvo).orElseThrow(() -> new ErroHttp(404, "membro_nao_encontrado"));
		if (PapelDaEquipe.deValor(membro.papel()) == PapelDaEquipe.DONO) {
			throw new ErroHttp(422, "dono_ja_publica");
		}
		permissoes.alterar(membro.id(), ligada.asBoolean(), limpo, quem.membroId());
		return saida(permissoes.membro(membro.id()).orElseThrow());
	}
}
