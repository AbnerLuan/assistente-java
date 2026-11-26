package br.com.confirmia.assistente.atendimento.retomada;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import tools.jackson.databind.JsonNode;

/**
 * Ler e gravar a retomada de um número (D3 e D8, rotas da equipe). Com {@code assistente.retomada.ativo} desligado as rotas respondem 404. A gravação
 * muda só o que veio no corpo; as regras (D3) são as de {@link ValidacaoDaRetomada}, e uma recusa não grava nada.
 */
@Component
@NoPerfilAtendimento
@EnableConfigurationProperties(PropriedadesDaRetomada.class)
public class ConfiguracaoDaRetomada {

	private static final String CORPO_INVALIDO = "corpo_invalido";

	private final RepositorioDaRetomada repositorio;
	private final Clock relogio;
	private final PropriedadesDaRetomada propriedades;

	ConfiguracaoDaRetomada(RepositorioDaRetomada repositorio, Clock relogio, PropriedadesDaRetomada propriedades) {
		this.repositorio = repositorio;
		this.relogio = relogio;
		this.propriedades = propriedades;
	}

	/** A chave desligada esconde a fatia inteira: 404, como se a rota não existisse. */
	public void exigirAtiva() {
		if (!propriedades.ativo()) {
			throw new ErroHttp(404, "Not Found");
		}
	}

	public Map<String, Object> ler(long numeroId) {
		return saida(repositorio.config(numeroId));
	}

	public Map<String, Object> gravar(long numeroId, JsonNode corpo) {
		if (corpo == null || !corpo.isObject()) {
			throw new ErroHttp(422, CORPO_INVALIDO);
		}
		ConfigDaRetomada atual = repositorio.config(numeroId);
		boolean ligada = corpo.has("ligada") ? booleano(corpo.get("ligada")) : atual.ligada();
		List<TentativaDaRetomada> tentativas = corpo.has("tentativas") ? tentativas(corpo.get("tentativas")) : atual.tentativas();
		String inicio = corpo.has("janela_inicio") ? texto(corpo.get("janela_inicio"), "janela_invalida") : atual.janelaInicio();
		String fim = corpo.has("janela_fim") ? texto(corpo.get("janela_fim"), "janela_invalida") : atual.janelaFim();
		List<String> dias = corpo.has("dias_da_semana") ? dias(corpo.get("dias_da_semana")) : atual.diasDaSemana();
		List<TentativaDaRetomada> limpas = ValidacaoDaRetomada.tentativas(tentativas, ligada);
		ValidacaoDaRetomada.janela(inicio, fim, dias);
		var nova = new ConfigDaRetomada(ligada, limpas, inicio, fim, ValidacaoDaRetomada.diasOrdenados(dias), atual.proximoEnvioEm(),
				atual.falhasSeguidas(), atual.pausadaPor(), atual.atualizadoEm());
		repositorio.gravarConfig(numeroId, nova, TempoDaRetomada.agora(relogio));
		return saida(repositorio.config(numeroId));
	}

	private static boolean booleano(JsonNode no) {
		if (no == null || !no.isBoolean()) {
			throw new ErroHttp(422, CORPO_INVALIDO);
		}
		return no.asBoolean();
	}

	private static String texto(JsonNode no, String codigo) {
		if (no == null || !no.isString()) {
			throw new ErroHttp(422, codigo);
		}
		return no.asString();
	}

	private static List<TentativaDaRetomada> tentativas(JsonNode no) {
		if (no == null || !no.isArray()) {
			throw new ErroHttp(422, "tentativas_invalidas");
		}
		var lista = new ArrayList<TentativaDaRetomada>();
		for (JsonNode item : no) {
			if (!item.isObject() || !item.path("apos_dias").isIntegralNumber() || !item.path("apos_dias").canConvertToInt()
					|| !item.path("texto").isString()) {
				throw new ErroHttp(422, "tentativas_invalidas");
			}
			lista.add(new TentativaDaRetomada(item.path("apos_dias").intValue(), item.path("texto").asString()));
		}
		return lista;
	}

	private static List<String> dias(JsonNode no) {
		if (no == null || !no.isArray()) {
			throw new ErroHttp(422, "janela_invalida");
		}
		var lista = new ArrayList<String>();
		for (JsonNode item : no) {
			if (!item.isString()) {
				throw new ErroHttp(422, "janela_invalida");
			}
			lista.add(item.asString());
		}
		return lista;
	}

	private static Map<String, Object> saida(ConfigDaRetomada config) {
		var tentativas = new ArrayList<Map<String, Object>>();
		for (TentativaDaRetomada t : config.tentativas()) {
			var item = new LinkedHashMap<String, Object>();
			item.put("apos_dias", t.aposDias());
			item.put("texto", t.texto());
			tentativas.add(item);
		}
		var saida = new LinkedHashMap<String, Object>();
		saida.put("ligada", config.ligada());
		saida.put("tentativas", tentativas);
		saida.put("janela_inicio", config.janelaInicio());
		saida.put("janela_fim", config.janelaFim());
		saida.put("dias_da_semana", config.diasDaSemana());
		saida.put("pausada_por", config.pausadaPor());
		return saida;
	}
}
