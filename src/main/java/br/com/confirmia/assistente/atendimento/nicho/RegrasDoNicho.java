package br.com.confirmia.assistente.atendimento.nicho;

import java.util.HashMap;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.ia.CamadasDaIa;
import br.com.confirmia.assistente.base.tempo.Monotonico;

/**
 * As regras herdadas do segmento do número (D10 e D11): o texto das regras da versão publicada do modelo do segmento (spec I1; a carga da V34 trouxe o de
 * {@code regras.md}), lido do banco a cada pedido pela chave {@code nicho}, para entrar no {@code system} antes das instruções da empresa. Sem nicho no número ou com a
 * chave desligada, não há regra (o prompt é o de hoje).
 */
@Component
@NoPerfilAtendimento
@EnableConfigurationProperties(PropriedadesDoNicho.class)
public class RegrasDoNicho {

	private static final Logger log = LoggerFactory.getLogger(RegrasDoNicho.class);

	/** Aviso "uma vez por número por hora", como o do {@code EscolhaDoProvedor}. */
	private static final long AVISO_NANOS = 3600L * 1_000_000_000L;

	private final PropriedadesDoNicho propriedades;
	private final CamadasDaIa camadas;
	private final Monotonico monotonico;
	private final Map<Long, Long> avisados = new HashMap<>();

	RegrasDoNicho(PropriedadesDoNicho propriedades, CamadasDaIa camadas, Monotonico monotonico) {
		this.propriedades = propriedades;
		this.camadas = camadas;
		this.monotonico = monotonico;
	}

	private synchronized boolean devidoAoAviso(long numeroId) {
		long agora = monotonico.nanos();
		Long ultimo = avisados.get(numeroId);
		if (ultimo != null && agora - ultimo < AVISO_NANOS) {
			return false;
		}
		avisados.put(numeroId, agora);
		return true;
	}

	/** A chave desligada esconde a fatia inteira: 404, como se a rota não existisse. */
	public boolean ativo() {
		return propriedades.ativo();
	}

	/** As regras do segmento com a versão publicada de onde saíram. */
	public record RegrasDoSegmento(String segmento, int versao, String texto) {
	}

	public @Nullable String doNumero(ConfigDoAtendimento.Config config) {
		RegrasDoSegmento regras = doNumeroComVersao(config);
		return regras == null ? null : regras.texto();
	}

	public @Nullable RegrasDoSegmento doNumeroComVersao(ConfigDoAtendimento.Config config) {
		String nicho = config.nicho();
		if (!propriedades.ativo() || nicho == null) {
			return null;
		}
		var modelo = camadas.segmentoPublicado(nicho);
		if (modelo.isEmpty()) {
			if (devidoAoAviso(config.numeroId())) {
				log.warn("Número {} com nicho '{}' sem modelo publicado: o prompt segue sem as regras do nicho", config.numeroId(), nicho);
			}
			return null;
		}
		return new RegrasDoSegmento(nicho, modelo.get().versao(), modelo.get().regras());
	}
}
