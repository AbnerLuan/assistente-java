package br.com.confirmia.assistente.atendimento.agenda;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.ia.CamadasDaIa;

/** As regras da agenda que valem hoje (AG4, DG4.9): a última versão publicada da camada, lida a cada pedido (publicar vale na resposta seguinte). */
@Component
@NoPerfilAtendimento
public class RegrasDaAgenda {

	private final CamadasDaIa camadas;

	RegrasDaAgenda(CamadasDaIa camadas) {
		this.camadas = camadas;
	}

	CamadasDaIa.RegrasDaAgenda publicadas() {
		return camadas.regrasDaAgendaPublicadas();
	}

	/** O bloco do {@code system}: logo depois das regras fixas, sem {@code cache_control}. */
	public static java.util.Map<String, Object> bloco(String texto) {
		var b = new java.util.LinkedHashMap<String, Object>();
		b.put("type", "text");
		b.put("text", "<regras_da_agenda>\n" + texto + "\n</regras_da_agenda>");
		return b;
	}
}
