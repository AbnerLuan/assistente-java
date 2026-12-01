package br.com.confirmia.assistente.atendimento.painel;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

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
 * Qualquer marcador de "a escrever" ({@code [..]} de 1 a 80 caracteres, como em {@link SecoesDaBase#comMarcador}) sai do exemplo: {@code [A JU ESCREVE: x]} vira {@code x}, sem os dois pontos vira nada.
 * Os exemplos são um enfeite da tela: qualquer falha ao montá-los devolve o objeto vazio, com aviso no log, e a configuração abre do mesmo jeito.
 */
@Component
@NoPerfilAtendimento
class ExemplosDasSecoes {

	private static final Logger LOG = LoggerFactory.getLogger(ExemplosDasSecoes.class);
	private static final Pattern MARCADOR = Pattern.compile("\\[[^\\[\\]]{1,80}\\]");

	/** O que vai em {@code exemplos_das_secoes}: só as seções que o modelo escreve (as outras ficam fora do JSON). */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	@JsonPropertyOrder({"servicos", "perguntas", "endereco", "pagamento", "outras"})
	record Exemplos(@JsonProperty("servicos") @Nullable String servicos, @JsonProperty("perguntas") @Nullable String perguntas,
			@JsonProperty("endereco") @Nullable String endereco, @JsonProperty("pagamento") @Nullable String pagamento,
			@JsonProperty("outras") @Nullable String outras) {

		static final Exemplos VAZIO = new Exemplos(null, null, null, null, null);
	}

	private final ConfigDoAtendimento configs;
	private final ModelosPublicados modelos;
	private final CamadasDaIa camadas;

	ExemplosDasSecoes(ConfigDoAtendimento configs, ModelosPublicados modelos, CamadasDaIa camadas) {
		this.configs = configs;
		this.modelos = modelos;
		this.camadas = camadas;
	}

	Exemplos de(long numeroId) {
		try {
			return modeloDoNumero(numeroId).map(modelo -> doModelo(modelo.base())).orElse(Exemplos.VAZIO);
		}
		catch (RuntimeException falha) {
			LOG.warn("Exemplos das seções do número {} não montados ({})", numeroId, falha.getClass().getSimpleName());
			return Exemplos.VAZIO;
		}
	}

	/** O modelo aplicado ao número (a versão gravada, só quando o segmento é o do próprio número); senão o publicado do segmento da conta. */
	private Optional<ModeloDeNicho> modeloDoNumero(long numeroId) {
		var config = configs.config(numeroId);
		boolean doNumero = config.nicho() != null && !config.nicho().isBlank();
		String segmento = doNumero ? config.nicho() : camadas.segmentoDoClienteAtual().orElse(null);
		if (segmento == null) {
			return Optional.empty();
		}
		if (doNumero && config.nichoVersao() != null) {
			return modelos.daVersao(segmento, config.nichoVersao()).or(() -> modelos.publicado(segmento));
		}
		return modelos.publicado(segmento);
	}

	static Exemplos doModelo(String base) {
		var secoes = SecoesDaBase.ler(base);
		var textos = new EnumMap<SecoesDaBase.Secao, @Nullable String>(SecoesDaBase.Secao.class);
		for (var secao : SecoesDaBase.Secao.values()) {
			String texto = limpo(secoes.getOrDefault(secao, ""));
			textos.put(secao, texto.isEmpty() ? null : texto);
		}
		return new Exemplos(textos.get(SecoesDaBase.Secao.SERVICOS), textos.get(SecoesDaBase.Secao.PERGUNTAS), textos.get(SecoesDaBase.Secao.ENDERECO),
				textos.get(SecoesDaBase.Secao.PAGAMENTO), textos.get(SecoesDaBase.Secao.OUTRAS));
	}

	/** Tira os marcadores de "a escrever": o texto depois dos dois pontos fica (se houver); os espaços que sobram nas pontas das linhas, não. */
	static String limpo(String texto) {
		String semMarcador = MARCADOR.matcher(texto).replaceAll(m -> {
			String dentro = m.group();
			int dois = dentro.indexOf(':');
			return java.util.regex.Matcher.quoteReplacement(dois < 0 ? "" : dentro.substring(dois + 1, dentro.length() - 1).strip());
		});
		var linhas = semMarcador.lines().map(String::stripTrailing).toList();
		return String.join("\n", linhas).strip();
	}
}
