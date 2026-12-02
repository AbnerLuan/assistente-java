package br.com.confirmia.assistente.agenda;

import java.util.List;

/** O motor de horários: o único lugar que decide o que está livre (a IA, o painel e o grupo usam o mesmo). */
public interface MotorDeHorarios {

	/** Os horários livres do serviço, na ordem da oferta inteligente. {@code agenda_desligada} se o portão fecha; {@code nao_encontrado} se a agenda ou o serviço não são do cliente. */
	List<Opcao> horariosLivres(ConsultaDeHorarios consulta);
}
