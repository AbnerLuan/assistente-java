package br.com.confirmia.assistente.agenda;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/** A retenção e a anonimização da agenda (D14), chamadas pela {@code Retencao} do atendimento, dentro da transação dela. */
public interface RetencaoDaAgenda {

	/** Apaga o que passou do prazo (o que tem exatamente o prazo fica) e devolve as contagens por tipo. */
	Map<String, Long> expurgar(Instant agora);

	/**
	 * Anonimiza os compromissos da conversa e os sem conversa nas agendas do número cujo telefone é uma das formas dadas (com e sem o nono dígito); devolve quantos.
	 */
	int anonimizarTitular(long numeroId, @Nullable Long conversaId, List<String> formasDoTelefone);
}
