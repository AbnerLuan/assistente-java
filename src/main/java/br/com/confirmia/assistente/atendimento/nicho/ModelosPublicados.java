package br.com.confirmia.assistente.atendimento.nicho;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.retomada.TentativaDaRetomada;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.ia.CamadasDaIa;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Os modelos de segmento como o agente do cliente os recebe (spec I3): lidos do banco pela versão publicada ({@link CamadasDaIa}), não mais dos arquivos do repositório. A
 * {@code base} do número é o texto das seções do modelo (uma seção só, a da carga da V34, vale como está; várias viram {@code ## título} e texto, na ordem). Retomadas e
 * seções vêm em JSON; um item malformado é ignorado (o que se publica é conferido na publicação).
 */
@Component
@NoPerfilAtendimento
public class ModelosPublicados {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final CamadasDaIa camadas;

	ModelosPublicados(CamadasDaIa camadas) {
		this.camadas = camadas;
	}

	/** Um item de {@code GET /api/atendimento/nichos}. */
	public List<ModelosDeNicho.ItemDaLista> lista() {
		return camadas.segmentosPublicados().stream().map(s -> new ModelosDeNicho.ItemDaLista(s.segmento(), s.versao(), s.nome())).toList();
	}

	public Optional<ModeloDeNicho> publicado(String segmento) {
		return camadas.segmentoPublicado(segmento).map(ModelosPublicados::comoModelo);
	}

	public Optional<ModeloDeNicho> daVersao(String segmento, int versao) {
		return camadas.segmentoNaVersao(segmento, versao).map(ModelosPublicados::comoModelo);
	}

	static ModeloDeNicho comoModelo(CamadasDaIa.ModeloDoSegmento m) {
		return new ModeloDeNicho(m.segmento(), m.versao(), m.nome(), m.instrucoes(), baseDeSecoes(m.baseSecoes()), tentativas(m.retomadas()),
				m.mensagemTransferencia(), m.regras());
	}

	/** O texto da base do número a partir das seções do modelo. */
	static String baseDeSecoes(String secoesJson) {
		JsonNode secoes = JSON.readTree(secoesJson);
		var textos = new ArrayList<String>();
		var unica = secoes.size() == 1;
		for (JsonNode secao : secoes) {
			String texto = secao.path("texto").asString("").strip();
			String titulo = secao.path("titulo").asString("").strip();
			if (texto.isEmpty()) {
				continue;
			}
			textos.add(unica || titulo.isEmpty() ? texto : "## " + titulo + "\n" + texto);
		}
		return String.join("\n\n", textos);
	}

	static List<TentativaDaRetomada> tentativas(String retomadasJson) {
		var saida = new ArrayList<TentativaDaRetomada>();
		for (JsonNode t : JSON.readTree(retomadasJson)) {
			if (t.path("apos_dias").isIntegralNumber() && t.path("texto").isString()) {
				saida.add(new TentativaDaRetomada(t.path("apos_dias").intValue(), t.path("texto").asString()));
			}
		}
		return List.copyOf(saida);
	}
}
