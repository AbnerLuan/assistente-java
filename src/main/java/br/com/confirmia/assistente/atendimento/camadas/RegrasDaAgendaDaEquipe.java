package br.com.confirmia.assistente.atendimento.camadas;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento.Config;
import br.com.confirmia.assistente.atendimento.IaNaNuvem;
import br.com.confirmia.assistente.atendimento.agenda.RegrasDaAgenda;
import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.ia.EdicaoDasCamadas;
import br.com.confirmia.assistente.base.equipe.ia.EdicaoDasCamadas.VersaoDasRegras;
import br.com.confirmia.assistente.base.equipe.ia.PublicacaoDasCamadas;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A aba "Regras da agenda" de Configurações › IA (AG4, DG4.9): a camada publicada com rascunho, prévia, publicação com motivo, histórico e "voltar para a versão N", no molde das regras
 * fixas. Quem grava e publica é o administrador de {@link ConfiguracoesDaIa} ({@code 403 "administrador"} aos demais); todos da equipe leem. Todo o SQL é de {@link EdicaoDasCamadas} e
 * {@link PublicacaoDasCamadas}.
 */
@Component
@NoPerfilAtendimento
public class RegrasDaAgendaDaEquipe {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final int MOTIVO_MIN = 3;
	private static final int MOTIVO_MAX = 500;

	private final ConfiguracoesDaIa base;
	private final EdicaoDasCamadas edicao;
	private final PublicacaoDasCamadas publicacao;
	private final Clock relogio;

	RegrasDaAgendaDaEquipe(ConfiguracoesDaIa base, EdicaoDasCamadas edicao, PublicacaoDasCamadas publicacao, Clock relogio) {
		this.base = base;
		this.edicao = edicao;
		this.publicacao = publicacao;
		this.relogio = relogio;
	}

	private static Map<String, Object> versao(VersaoDasRegras v, boolean comTexto) {
		var m = new LinkedHashMap<String, Object>();
		m.put("versao", v.versao());
		m.put("publicado_em", v.publicadoEm());
		m.put("publicado_por", v.publicadoPor());
		m.put("motivo", v.motivo());
		if (comTexto) {
			m.put("texto", v.texto());
		}
		m.put("tamanho", v.tamanho());
		return m;
	}

	private static String texto(JsonNode corpo, boolean obrigatorio) {
		JsonNode no = corpo.get("texto");
		if (no == null || no.isNull() || (no.isString() && no.asString().isBlank())) {
			if (obrigatorio) {
				throw new ErroHttp(422, "texto_obrigatorio");
			}
			return "";
		}
		if (!no.isString()) {
			throw new ErroHttp(422, "texto_invalido");
		}
		if (no.asString().length() > PublicacaoDasCamadas.MAX_TEXTO) {
			throw new ErroHttp(422, "texto_longo_demais");
		}
		return no.asString();
	}

	private static String motivo(JsonNode corpo) {
		JsonNode no = corpo.get("motivo");
		if (no == null || no.isNull() || (no.isString() && no.asString().isBlank())) {
			throw new ErroHttp(422, "motivo_obrigatorio");
		}
		if (!no.isString() || no.asString().strip().length() < MOTIVO_MIN || no.asString().strip().length() > MOTIVO_MAX) {
			throw new ErroHttp(422, "motivo_invalido");
		}
		return no.asString().strip();
	}

	private static @Nullable Integer baseVersao(JsonNode corpo) {
		JsonNode no = corpo.get("base_versao");
		if (no == null || no.isNull()) {
			return null;
		}
		if (!no.isIntegralNumber() || !no.canConvertToInt()) {
			throw new ErroHttp(422, "base_versao_invalido");
		}
		return no.intValue();
	}

	public Map<String, Object> regras(SessaoDaEquipe membro) {
		var atual = edicao.ultimaDasRegrasDaAgenda().orElseThrow(() -> new ErroHttp(500, "regras_da_agenda_sem_versao"));
		var saida = new LinkedHashMap<String, Object>();
		saida.put("publicada", versao(atual, true));
		saida.put("rascunho", edicao.rascunho(EdicaoDasCamadas.CAMADA_REGRAS_DA_AGENDA).map(r -> {
			var m = new LinkedHashMap<String, Object>();
			m.put("texto", JSON.readTree(r.conteudo()).path("texto").asString(""));
			m.put("base_versao", r.baseVersao());
			m.put("atualizado_em", r.atualizadoEm());
			m.put("atualizado_por", r.atualizadoPor());
			return m;
		}).orElse(null));
		saida.put("pode_publicar", base.administrador(membro));
		saida.put("texto_max", PublicacaoDasCamadas.MAX_TEXTO);
		return saida;
	}

	public Map<String, Object> salvarRascunho(SessaoDaEquipe membro, JsonNode corpo) {
		base.exigirAdministrador(membro);
		var conteudo = JSON.createObjectNode();
		conteudo.put("texto", texto(corpo, false));
		edicao.gravarRascunho(EdicaoDasCamadas.CAMADA_REGRAS_DA_AGENDA, conteudo.toString(), baseVersao(corpo), OffsetDateTime.now(relogio), membro.membroId());
		return regras(membro);
	}

	public void descartarRascunho(SessaoDaEquipe membro) {
		base.exigirAdministrador(membro);
		edicao.apagarRascunho(EdicaoDasCamadas.CAMADA_REGRAS_DA_AGENDA);
	}

	/** O {@code system} de exemplo com o texto (o do rascunho na tela) no lugar das regras da agenda publicadas, na posição que a IA recebe. */
	public Map<String, Object> previa(JsonNode corpo) {
		String texto = texto(corpo, true);
		var exemplo = new Config(0L, "desligado", 0L, 1.0, 8, 120, 30, "{}", "America/Sao_Paulo", 30, 12, "", 10, "", "",
				"(instruções da empresa: entram aqui)",
				"(base de conhecimento da empresa: entra aqui)", "", "atendimento", "[]", null, null, null);
		var system = new ArrayList<>(IaNaNuvem.montarSystem(exemplo, null));
		system.add(1, RegrasDaAgenda.bloco(texto.strip()));
		var m = new LinkedHashMap<String, Object>();
		m.put("system", system);
		return m;
	}

	public Map<String, Object> publicar(SessaoDaEquipe membro, JsonNode corpo) {
		base.exigirAdministrador(membro);
		String texto = texto(corpo, true);
		int nova = publicacao.publicarRegrasDaAgenda(texto, motivo(corpo), membro.membroId(), baseVersao(corpo));
		return resultado(nova);
	}

	public List<Map<String, Object>> historico() {
		return edicao.historicoDasRegrasDaAgenda().stream().map(v -> versao(v, false)).toList();
	}

	public Map<String, Object> umaVersao(int numero) {
		return versao(edicao.versaoDasRegrasDaAgenda(numero).orElseThrow(() -> new ErroHttp(404, "versao_inexistente")), true);
	}

	public Map<String, Object> voltar(SessaoDaEquipe membro, int numero, JsonNode corpo) {
		base.exigirAdministrador(membro);
		String porque = motivo(corpo);
		var antiga = edicao.versaoDasRegrasDaAgenda(numero).orElseThrow(() -> new ErroHttp(404, "versao_inexistente"));
		int nova = publicacao.publicarRegrasDaAgenda(antiga.texto(), porque, membro.membroId(), null);
		return resultado(nova);
	}

	private static Map<String, Object> resultado(int versao) {
		var m = new LinkedHashMap<String, Object>();
		m.put("versao", versao);
		return m;
	}
}
