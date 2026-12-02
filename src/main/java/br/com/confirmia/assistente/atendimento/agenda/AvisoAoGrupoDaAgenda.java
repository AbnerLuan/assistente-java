package br.com.confirmia.assistente.atendimento.agenda;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.EnviosDaAgenda;
import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.concorrencia.TravasDeEnvio;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.canal.Canais;
import br.com.confirmia.assistente.canal.Envio;
import br.com.confirmia.assistente.canal.NumeroDoCanal;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;

/**
 * O aviso da agenda à equipe (AG4, DG4.16) no grupo interno do número, pelo caminho do {@code Transferencias#avisar}: lock {@code (número, grupo)}, trava de envio, e a
 * {@code mensagem_enviada} do canal com {@code conversa_id} nulo; nunca dois locks de conversa ao mesmo tempo. Reserva {@code (evento, aviso_da_equipe)} antes (no máximo um aviso por
 * evento). Sem grupo configurado, nada. O texto só leva serviço, horário e o nome dado ao marcar; nunca fala do contato nem de observação, e não vai a log.
 */
@Component
@NoPerfilAtendimento
class AvisoAoGrupoDaAgenda {

	private static final Logger log = LoggerFactory.getLogger(AvisoAoGrupoDaAgenda.class);
	static final String SEM_GRUPO = "sem_grupo";

	private final EnviosDaAgenda envios;
	private final ConfigDoAtendimento configs;
	private final RepositorioDeNumeros numeros;
	private final Canais canais;
	private final LocksDeConversa locks;
	private final TravasDeEnvio travas;

	AvisoAoGrupoDaAgenda(EnviosDaAgenda envios, ConfigDoAtendimento configs, RepositorioDeNumeros numeros, Canais canais, LocksDeConversa locks, TravasDeEnvio travas) {
		this.envios = envios;
		this.configs = configs;
		this.numeros = numeros;
		this.canais = canais;
		this.locks = locks;
		this.travas = travas;
	}

	/** O desfecho: {@code enviada}, {@code falhou}, {@code incerta}, {@code pulada} (já reservado) ou {@link #SEM_GRUPO}. */
	String avisar(long eventoId, long numeroId, String texto) {
		String grupo = configs.config(numeroId).grupoInternoJid();
		if (grupo == null || grupo.isEmpty()) {
			return SEM_GRUPO;
		}
		Numero numero = numeros.achar(numeroId).orElse(null);
		if (numero == null || !numero.ativo()) {
			return SEM_GRUPO;
		}
		var reserva = envios.reservar(eventoId, numeroId, EnviosDaAgenda.AVISO_DA_EQUIPE);
		if (reserva.isEmpty()) {
			return MensagemAoContatoDaAgenda.PULADA;
		}
		long id = reserva.get();
		try {
			var canal = canais.doNumero(new NumeroDoCanal(numero.id(), numero.instancia(), numero.telefone(), numero.botLid(), numero.ativo(), numero.status()));
			Envio envio = locks.comLock(numero.id(), grupo, () -> travas.comTrava(grupo, numero.id(), texto, () -> canal.enviarTexto(grupo, texto, null)));
			String desfecho = envio.ok() ? "enviada" : envio.incerto() ? "incerta" : "falhou";
			envios.concluir(id, desfecho, envio.ok() ? envio.waMsgId() : null);
			return desfecho;
		}
		catch (RuntimeException falha) {
			log.error("Agenda: falha ao avisar a equipe (número {}, {})", numeroId, falha.getClass().getSimpleName());
			envios.concluir(id, "incerta", null);
			return "incerta";
		}
	}
}
