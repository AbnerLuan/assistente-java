package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.base.whatsapp.CanalDoNumero;
import br.com.confirmia.assistente.base.whatsapp.Envio;
import br.com.confirmia.assistente.numeros.EvolutionFalsa;

/**
 * CA16.10 (parser do canal real, D9): {@code CanalDoNumero.verificarWhatsapp(List<String>) -> Map<String, String>} ordenado (telefone para jid
 * ou null), contra a EvolutionFalsa no loopback. Portados de test_ca26_8_canal_real_* e test_ca26_10_canal_real_*. O timeout de leitura de 10 s
 * (TIMEOUT_VERIFICAR) nao e conferido aqui: seria espera real (fica no revisor; o canal usa o mesmo cliente HTTP com 10 s do fetchInstances).
 */
class VerificarWhatsappDoCanalTest extends BaseDoEnvioEmMassa {

	private CanalDoNumero canal() {
		return canal(numA);
	}

	@Test
	void ca16_10_canal_resolve_o_nono_digito_marca_quem_nao_tem_e_preserva_a_ordem() { // port: test_ca26_8_canal_real_verificar_whatsapp_resolve_...
		evo.corpoDosNumeros("[{\"exists\":true,\"jid\":\"553187654321@s.whatsapp.net\",\"number\":\"5531987654321\"},"
				+ "{\"exists\":false,\"jid\":\"" + jidDe(tel(2)) + "\",\"number\":\"" + tel(2) + "\"}]");
		Map<String, String> r = canal().verificarWhatsapp(List.of("5531987654321", tel(2), tel(3)));
		assertThat(r).containsEntry("5531987654321", "553187654321@s.whatsapp.net").containsEntry(tel(2), null).containsEntry(tel(3), null);
		assertThat(r.keySet()).containsExactly("5531987654321", tel(2), tel(3));
		var pedido = evo.chamadas("numeros").getFirst();
		assertThat(pedido.metodo()).isEqualTo("POST");
		assertThat(pedido.caminho()).isEqualTo("/chat/whatsappNumbers/atend-a");
		assertThat(numerosDe(pedido.corpo())).containsExactly("5531987654321", tel(2), tel(3));
		assertThat(pedido.header("apikey")).isEqualTo(EvolutionFalsa.CHAVE);
	}

	@Test
	void ca16_10_canal_um_telefone_e_uma_resposta_sem_o_nono_digito_no_number() { // port: ..._um_telefone_e_uma_resposta_sem_o_nono_digito_no_number
		evo.corpoDosNumeros("[{\"exists\":true,\"jid\":\"553187654321@s.whatsapp.net\",\"number\":\"553187654321\"}]");
		assertThat(canal().verificarWhatsapp(List.of("5531987654321"))).containsOnly(Map.entry("5531987654321", "553187654321@s.whatsapp.net"));
	}

	@Test
	void ca16_10_canal_sem_o_number_a_chave_e_o_telefone_do_jid() {
		evo.corpoDosNumeros("[{\"exists\":true,\"jid\":\"" + jidDe(tel(1)) + "\"}]");
		assertThat(canal().verificarWhatsapp(List.of(tel(1), tel(2)))).containsEntry(tel(1), jidDe(tel(1))).containsEntry(tel(2), null);
	}

	@ParameterizedTest
	@ValueSource(strings = {"500", "404", "403", "nao_json", "derrubar", "vazio"})
	void ca16_10_canal_falha_da_evolution_levanta(String modo) { // port: test_ca26_8_canal_real_falha_da_evolution_levanta
		evo.falhar("numeros", modo);
		assertThatThrownBy(() -> canal().verificarWhatsapp(List.of(tel(1)))).as(modo).isInstanceOf(RuntimeException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = {"objeto", "string", "nulo", "numero"})
	void ca16_10_canal_resposta_200_que_nao_e_lista_nao_pode_virar_sem_whatsapp(String modo) { // port: ..._resposta_200_que_nao_e_lista_...
		evo.falhar("numeros", modo);
		assertThatThrownBy(() -> canal().verificarWhatsapp(List.of(tel(1)))).as(modo).isInstanceOf(RuntimeException.class)
				.hasMessageContaining("resposta inesperada ao verificar telefones");
	}

	@Test
	void ca16_10_canal_de_outro_perfil_levanta_sem_chamar() { // port: test_ca26_8_canal_real_de_outro_perfil_levanta_sem_chamar
		jdbc.sql("UPDATE numero SET instancia = 'pessoal-x' WHERE id = ?").param(numA).update();
		assertThatThrownBy(() -> canal().verificarWhatsapp(List.of(tel(1)))).isInstanceOf(RuntimeException.class);
		assertThat(evo.pedidos()).isEmpty();
		assertThat(log.tem("ERROR", "verificar telefones")).isTrue();
		assertThat(log.tudo()).doesNotContain(tel(1));
	}

	@Test
	void ca16_10_canal_ignora_itens_malformados_e_so_conta_exists_true_booleano() { // port: test_ca26_8_canal_real_ignora_itens_malformados
		evo.corpoDosNumeros("[\"x\", null, 5, {\"exists\":true}, {\"exists\":\"true\",\"jid\":\"" + jidDe(tel(1)) + "\",\"number\":\"" + tel(1) + "\"},"
				+ "{\"exists\":1,\"jid\":\"" + jidDe(tel(4)) + "\",\"number\":\"" + tel(4) + "\"},"
				+ "{\"exists\":true,\"jid\":\"naoejid\",\"number\":\"" + tel(2) + "\"},"
				+ "{\"exists\":true,\"jid\":\"" + jidDe(tel(3)) + "\",\"number\":\"" + tel(3) + "\"}]");
		var r = canal().verificarWhatsapp(List.of(tel(1), tel(2), tel(3), tel(4)));
		assertThat(r.get(tel(3))).isEqualTo(jidDe(tel(3)));
		assertThat(r.get(tel(1))).isNull();
		assertThat(r.get(tel(2))).isNull();
		assertThat(r.get(tel(4))).isNull();
	}

	@Test
	void ca16_10_canal_number_com_digito_nao_ascii_nao_vira_chave() {
		evo.corpoDosNumeros("[{\"exists\":true,\"jid\":\"" + jidDe(tel(1)) + "\",\"number\":\"٥٥١١\"}]");
		var r = canal().verificarWhatsapp(List.of(tel(1)));
		assertThat(r.get(tel(1))).as("sem number valido, vale o telefone do jid").isEqualTo(jidDe(tel(1)));
	}

	@Test
	void ca16_10_canal_lista_vazia_de_telefones_nao_quebra() {
		assertThat(canal().verificarWhatsapp(List.of())).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = {"400", "404"})
	void ca16_10_canal_real_marca_recusado_no_4xx(String modo) { // port: test_ca26_10_canal_real_marca_recusado_no_4xx_e_incerto_no_5xx
		evo.falhar("sendtext", modo);
		Envio r = enviar(canal(), numA, jidDe(tel(1)), "oi", null);
		assertThat(r.ok()).isFalse();
		assertThat(r.recusado()).isTrue();
		assertThat(r.incerto()).isFalse();
	}

	@Test
	void ca16_10_canal_real_marca_incerto_no_5xx() {
		evo.falhar("sendtext", "500");
		Envio r = enviar(canal(), numA, jidDe(tel(1)), "oi", null);
		assertThat(r.ok()).isFalse();
		assertThat(r.recusado()).isFalse();
		assertThat(r.incerto()).isTrue();
	}

	@Test
	void ca16_10_envio_recusado_nao_entra_na_comparacao() { // port: test_ca26_10_envio_recusado_nao_entra_na_comparacao
		assertThat(new Envio(true, "X")).isEqualTo(new Envio(true, "X", false, false));
		assertThat(new Envio(false, null, false, true)).isEqualTo(new Envio(false, null));
	}
}
