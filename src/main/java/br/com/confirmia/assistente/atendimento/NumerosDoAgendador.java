package br.com.confirmia.assistente.atendimento;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.canal.CanalDoNumero;
import br.com.confirmia.assistente.canal.Canais;
import br.com.confirmia.assistente.canal.NumeroDoCanal;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;

/**
 * O único ponto em que o agendador lê o número do bot (módulo {@code numeros}): se está parado e o canal dele. Cada pergunta é uma
 * leitura de {@code numero} por id, como antes.
 */
@Component
@NoPerfilAtendimento
public class NumerosDoAgendador {

	private final RepositorioDeNumeros numeros;
	private final Canais canais;

	NumerosDoAgendador(RepositorioDeNumeros numeros, Canais canais) {
		this.numeros = numeros;
		this.canais = canais;
	}

	/** Número desativado (o webhook ignora tudo dele), desconectado ou inexistente: a IA não responde às cegas por ele. */
	public boolean parado(long numeroId) {
		Numero numero = numeros.achar(numeroId).orElse(null);
		return numero == null || !numero.ativo() || "desconectado".equals(numero.status());
	}

	/** A instância da Evolution do número (só para o log da conversa aberta), ou {@code null} se ele não existe mais. */
	@Nullable
	public String instancia(long numeroId) {
		return numeros.achar(numeroId).map(Numero::instancia).orElse(null);
	}

	/** O canal do número, ou {@code null} se ele não existe mais. */
	@Nullable
	public CanalDoNumero canal(long numeroId) {
		Numero n = numeros.achar(numeroId).orElse(null);
		if (n == null) {
			return null;
		}
		return canais.doNumero(new NumeroDoCanal(n.id(), n.instancia(), n.telefone(), n.botLid(), n.ativo(), n.status()));
	}
}
