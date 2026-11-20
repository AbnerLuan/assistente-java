package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * CA11b.1 e CA11b.12: com CENTRAL_NUMERO formatado ("+55 00 00000-0011") so o jid derivado (5500000000011) recebe, e o MEU_JID
 * (5500000000001) e as demais conversas nunca recebem.
 */
@Timeout(180)
class RotinaNumeroFormatadoTest extends BaseDaRotina {

	static final String JID_CENTRAL = "5500000000011@s.whatsapp.net";

	@DynamicPropertySource
	static void numeroFormatado(DynamicPropertyRegistry registro) {
		sobrescrever("assistente.central.numero", "+55 00 00000-0011");
	}

	@Override
	protected String donoDaRotina() {
		return JID_CENTRAL;
	}

	// port: test_central_numero_formatado_e_aceito, test_isolamento_envio_so_para_a_conversa_do_dono_da_central
	@Test
	void ca11b_12_numero_formatado_e_aceito_e_so_o_jid_derivado_recebe() {
		conv(DONO);
		conv(OUTRO);
		convNoNumero(numeroBeta(), JID_CENTRAL);
		var i = item();
		i.put("jid", OUTRO);
		i.put("conversa_id", 1);
		i.put("numero", OUTRO);
		falsa.lembretes.add(i);
		falsa.pendentes.add(rev());
		voltaCompleta();
		assertThat(todosOsEnvios()).hasSize(2);
		assertThat(todosOsEnvios()).allSatisfy(e -> assertThat(e.number()).isEqualTo(JID_CENTRAL));
		assertThat(num(reserva().get("conversa_id"))).isEqualTo(dono.id());
		assertThat(contar("mensagem_enviada", "conversa_id <> ?", dono.id())).isZero();
	}
}
