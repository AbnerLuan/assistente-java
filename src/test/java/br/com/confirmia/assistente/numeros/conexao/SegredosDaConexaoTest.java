package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.numeros.EvolutionFalsa;
import br.com.confirmia.assistente.numeros.HealthchecksFalso;

/**
 * CA07.21 (garantia 5): o QR (do create, do connect, do qrcode.updated e o ecoado num 500), o hash, o token da
 * criacao, a apikey, o token do webhook e a HC_NUMEROS_URL nao aparecem no log, no banco nem em respostas alem das de
 * conectar-novo, /qr e /reconectar (e nessas so o QR). Porta test_ca03_6_qr_e_hash_nunca_em_log_nem_banco.
 */
@ExtendWith(OutputCaptureExtension.class)
class SegredosDaConexaoTest extends BaseDeConexao {

	private static final String QR = "iVBORw0KGgoQRSEGREDO";

	private List<String> proibidosEmTodoLugar() {
		var l = new ArrayList<String>();
		l.add(EvolutionFalsa.HASH);
		l.add(EvolutionFalsa.CHAVE);
		l.add(SEGREDO_DO_WEBHOOK);
		l.add(HealthchecksFalso.SEGREDO);
		l.add(hc.url());
		l.add(EvolutionFalsa.qr(999999));
		l.addAll(evo.tokensRecebidos());
		for (String i : List.of("joao-vendas", "b", "c", principal())) {
			l.add(tokenDoWebhook(i));
		}
		return l;
	}

	private void semSegredo(String onde, String texto, boolean permiteQr) {
		for (String s : proibidosEmTodoLugar()) {
			assertThat(texto).as(onde + " nao pode ter " + s.substring(0, Math.min(8, s.length())) + "...").doesNotContain(s);
		}
		if (!permiteQr) {
			assertThat(texto).as(onde + " nao pode ter QR").doesNotContain(QR);
		}
	}

	// port: test_ca03_6_qr_e_hash_nunca_em_log_nem_banco, test_ca35_8_qr_do_connect_nunca_vai_para_o_log
	@Test
	void ca07_21_nenhum_segredo_em_log_banco_ou_resposta_no_caminho_feliz_e_nos_erros(CapturedOutput saida) {
		var comQr = new ArrayList<MvcResult>();
		var semQr = new ArrayList<MvcResult>();
		comQr.add(conectarNovo("joao-vendas", "João"));
		long b = numero("b", "close");
		comQr.add(qr(b));
		comQr.add(reconectar(b));
		esperar200(postarEvento("b", "qrcode.updated", mapa("qrcode", mapa("base64", qrPng(55)))));
		esperar(() -> estado.qrAtual("b").isPresent());
		semQr.add(get("/api/numeros"));
		semQr.add(consultarStatus(b));
		semQr.add(sincronizar(b));
		// agora tudo falhando, com o corpo do erro ecoando QR, hash, apikey e a URL do webhook
		for (String rota : new String[] { "create", "connect", "state", "fetch", "webhook", "delete", "logout" }) {
			evo.falhar(rota, "500");
		}
		comQr.add(conectarNovo("c", "C"));
		avancar(61);
		comQr.add(qr(b));
		comQr.add(reconectar(b));
		semQr.add(desconectar(b));
		semQr.add(delete(b));
		hc.status(500);
		verificacao.verificarNumeros();
		verificacao.verificarNumeros();
		verificacao.verificarNumeros();
		for (MvcResult r : comQr) {
			semSegredo("resposta " + status(r), texto(r), true);
		}
		for (MvcResult r : semQr) {
			semSegredo("resposta " + status(r), texto(r), false);
		}
		semSegredo("log", saida.getAll(), false);
		semSegredo("banco", despejoDoBanco(), false);
		assertThat(saida.getAll()).doesNotContain("\"erro\"").doesNotContain("interno");
	}

	@Test
	void ca07_21_o_qr_ecoado_num_500_do_create_do_connect_e_do_state_nao_vai_para_o_log(CapturedOutput saida) {
		long b = numero("b", "close");
		evo.falhar("connect", "500");
		espera502(qr(b), "evolution_indisponivel");
		evo.falhar("state", "500");
		espera502(qr(b), "evolution_indisponivel");
		evo.falhar("create", "500");
		espera502(conectarNovo("joao-vendas", "J"), "evolution_indisponivel");
		assertThat(saida.getAll()).doesNotContain(QR).doesNotContain(EvolutionFalsa.HASH).doesNotContain(EvolutionFalsa.CHAVE);
	}

	@Test
	void ca07_21_o_qr_nao_vai_para_a_auditoria() {
		var r = conectarNovo("joao-vendas", "J");
		long b = numero("b", "close");
		reconectar(b);
		assertThat(auditoriaDeNumeros().toString()).doesNotContain(QR).doesNotContain("base64");
		assertThat(texto(r)).contains(QR);
	}

	@Test
	void ca07_21_o_qr_do_webhook_nao_vai_para_banco_log_nem_get_api_numeros(CapturedOutput saida) {
		long b = numero("b", "connecting");
		estado.marcarPareamento(b);
		esperar200(postarEvento("b", "qrcode.updated", mapa("qrcode", mapa("base64", "data:image/png;base64,QUJDREVGR0hJSktMTU5P"))));
		esperar(() -> estado.qrAtual("b").isPresent());
		assertThat(saida.getAll()).doesNotContain("QUJDREVGR0hJSktMTU5P");
		assertThat(despejoDoBanco()).doesNotContain("QUJDREVGR0hJSktMTU5P");
		assertThat(texto(get("/api/numeros"))).doesNotContain("QUJDREVGR0hJSktMTU5P");
	}
}
