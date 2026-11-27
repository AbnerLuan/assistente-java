package br.com.confirmia.assistente.atendimento.retomada;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * A configuração da retomada (spec "Atendimento que vende", fatia VR, ADR-010): {@code assistente.retomada.*}. A chave {@code ativo} vem desligada: com
 * ela desligada nada é enviado, nada é gravado e as rotas respondem 404 (a produção segue idêntica).
 *
 * @param idadeMaximaDias a última mensagem do contato tem no máximo estes dias (D2.8)
 * @param tetoPorContato30Dias no máximo estas retomadas por contato em 30 dias corridos, somando as sequências (D2)
 * @param intervaloMinS espaçamento mínimo, em segundos, entre duas retomadas do mesmo número (D5.3)
 * @param intervaloMaxS espaçamento máximo, em segundos
 * @param palavrasDeSaida as frases inteiras (normalizadas) que marcam o contato como "sem retomada" (D4)
 */
@ConfigurationProperties("assistente.retomada")
public record PropriedadesDaRetomada(@DefaultValue("false") boolean ativo, @DefaultValue("30") int idadeMaximaDias,
		@DefaultValue("6") int tetoPorContato30Dias, @DefaultValue("45") int intervaloMinS, @DefaultValue("180") int intervaloMaxS,
		@DefaultValue({
				"parar", "pare", "para de mandar", "sair", "nao quero", "nao tenho interesse", "sem interesse", "remover",
				"me tira da lista", "nao me mande mais", "stop", "chega", "descadastrar"}) List<String> palavrasDeSaida) {

	public PropriedadesDaRetomada {
		if (idadeMaximaDias < 1 || tetoPorContato30Dias < 1 || intervaloMinS < 1 || intervaloMaxS < intervaloMinS) {
			throw new IllegalArgumentException("assistente.retomada.*: idade, teto e intervalo precisam ser positivos, com o mínimo não acima do máximo");
		}
		palavrasDeSaida = List.copyOf(palavrasDeSaida);
	}

	/** Os valores de sempre (os mesmos dos padrões acima), para quem monta a retomada sem o contexto do Spring. */
	public static PropriedadesDaRetomada valoresDeSempre(boolean ativo) {
		return new PropriedadesDaRetomada(ativo, 30, 6, 45, 180, List.of("parar", "pare", "para de mandar", "sair", "nao quero", "nao tenho interesse",
				"sem interesse", "remover", "me tira da lista", "nao me mande mais", "stop", "chega", "descadastrar"));
	}
}
