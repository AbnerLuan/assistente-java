package br.com.confirmia.assistente.atendimento.painel;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.atendimento.nicho.ModeloDeNicho;
import br.com.confirmia.assistente.atendimento.nicho.ModelosPublicados;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.ia.CamadasDaIa;
import br.com.confirmia.assistente.base.texto.SecoesDaBase;

/**
 * Os exemplos em cinza da tela "Configurar a IA" (spec U5, lote 7, U19c): o que o modelo do segmento da conta escreve em cada seção da base, no formato de {@link SecoesDaBase}
 * (chaves {@code servicos}, {@code perguntas}, {@code endereco}, {@code pagamento}, {@code outras}). O modelo é o que foi aplicado ao número (a versão gravada); sem versão, o publicado
 * do segmento do número ou, faltando este, o do segmento da conta. Só entram as seções em que o modelo escreve algo; sem modelo, o mapa é vazio e a tela usa os exemplos que já tem.
 * Os marcadores internos de "a escrever" ({@code [A JU ESCREVE: x]}) saem do exemplo: viram o texto de dentro ({@code x}) ou nada.
 */
@Component
@NoPerfilAtendimento
class ExemplosDasSecoes {

	private static final Pattern MARCADOR = Pattern.compile("\\[A JU ESCREVE(?::\\s*([^\\[\\]]*))?\\]");
	private static final Map<SecoesDaBase.Secao, String> CHAVES = Map.of(SecoesDaBase.Secao.SERVICOS, "servicos", SecoesDaBase.Secao.PERGUNTAS, "perguntas",
			SecoesDaBase.Secao.ENDERECO, "endereco", SecoesDaBase.Secao.PAGAMENTO, "pagamento", SecoesDaBase.Secao.OUTRAS, "outras");

	private final ConfigDoAtendimento configs;
	private final ModelosPublicados modelos;
	private final CamadasDaIa camadas;

	ExemplosDasSecoes(ConfigDoAtendimento configs, ModelosPublicados modelos, CamadasDaIa camadas) {
		this.configs = configs;
		this.modelos = modelos;
		this.camadas = camadas;
	}

	Map<String, String> de(long numeroId) {
		var saida = new LinkedHashMap<String, String>();
		modeloDoNumero(numeroId).ifPresent(modelo -> doModelo(modelo.base(), saida));
		return saida;
	}

	private Optional<ModeloDeNicho> modeloDoNumero(long numeroId) {
		var config = configs.config(numeroId);
		String segmento = config.nicho() == null || config.nicho().isBlank() ? camadas.segmentoDoClienteAtual().orElse(null) : config.nicho();
		if (segmento == null) {
			return Optional.empty();
		}
		if (config.nichoVersao() != null) {
			return modelos.daVersao(segmento, config.nichoVersao()).or(() -> modelos.publicado(segmento));
		}
		return modelos.publicado(segmento);
	}

	static void doModelo(String base, Map<String, String> saida) {
		var secoes = SecoesDaBase.ler(base);
		for (var secao : SecoesDaBase.Secao.values()) {
			String texto = limpo(secoes.getOrDefault(secao, ""));
			if (!texto.isEmpty()) {
				saida.put(CHAVES.get(secao), texto);
			}
		}
	}

	/** Tira os marcadores internos: o texto de dentro fica; os espaços que sobram nas pontas das linhas, não. */
	static String limpo(String texto) {
		String semMarcador = MARCADOR.matcher(texto).replaceAll(m -> java.util.regex.Matcher.quoteReplacement(m.group(1) == null ? "" : m.group(1).strip()));
		var linhas = semMarcador.lines().map(String::stripTrailing).toList();
		return String.join("\n", linhas).strip();
	}
}
