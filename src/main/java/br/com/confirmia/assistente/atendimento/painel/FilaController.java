package br.com.confirmia.assistente.atendimento.painel;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.atendimento.EsperandoAEquipe;
import br.com.confirmia.assistente.atendimento.Transferencias;
import br.com.confirmia.assistente.atendimento.painel.infra.ConsultaDoPainel;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.Permissoes;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import br.com.confirmia.assistente.base.whatsapp.Jids;
import jakarta.servlet.http.HttpServletRequest;

/** A fila de clientes aguardando um atendente (rotas.py:598-635, spec 07): a espera mais longa primeiro. {@code ultima_mensagem} e o {@code motivo} livre podem ser null (spec P, D17.1). */
@RestController
@NoPerfilAtendimento
class FilaController {

	private static final int LIMITE_ALERTA_PADRAO = 10;

	private final ConsultaDoPainel consulta;
	private final Transferencias transferencias;
	private final Permissoes permissoes;

	FilaController(ConsultaDoPainel consulta, Transferencias transferencias, Permissoes permissoes) {
		this.consulta = consulta;
		this.transferencias = transferencias;
		this.permissoes = permissoes;
	}

	@GetMapping("/api/atendimento/aguardando")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_fila", nivel = "ver")
	List<Map<String, Object>> aguardando(HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long numeroId = Pydantic.inteiroDaConsulta(requisicao, erros, "numero_id", 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		String filtro = numeroId == null ? "" : " AND c.numero_id = ?";
		String sql = "SELECT a.conversa_id, c.numero_id, n.apelido AS numero_apelido, c.apelido AS nome, c.jid, "
				+ "a.motivo_transferencia, a.aguardando_humano_desde AS desde, a.alertas_enviados, "
				+ "(SELECT cfg.alerta_sem_resposta_min FROM atendimento_config cfg WHERE cfg.numero_id = c.numero_id) AS limite_min "
				+ "FROM atendimento_conversa a JOIN conversa c ON c.id = a.conversa_id JOIN numero n ON n.id = c.numero_id "
				+ "WHERE " + EsperandoAEquipe.condicao("a", "c") + filtro
				+ " ORDER BY a.aguardando_humano_desde, a.conversa_id";
		var linhas = numeroId == null ? consulta.varios(sql) : consulta.varios(sql, numeroId);
		// Spec P, D17.1: sem atendimento_conversas (fora da instalação) a prévia da mensagem sai null; o telefone fica, a fila precisa dele
		boolean comPrevia = permissoes.veTextoDasMensagens(sessao);
		var saida = new ArrayList<Map<String, Object>>();
		for (var linha : linhas) {
			long conversaId = ((Number) linha.get("conversa_id")).longValue();
			String jid = (String) linha.get("jid");
			String telefone = Jids.telefoneDoJid(jid);
			var item = new LinkedHashMap<String, Object>();
			item.put("conversa_id", linha.get("conversa_id"));
			item.put("numero_id", linha.get("numero_id"));
			item.put("numero_apelido", linha.get("numero_apelido"));
			item.put("nome", linha.get("nome"));
			item.put("telefone", telefone == null || telefone.isEmpty() ? jid : telefone);
			String motivo = (String) linha.get("motivo_transferencia");
			// Spec P, D17.1: o motivo livre pode ter dado de saúde; sem atendimento_conversas só o rótulo fixo das automáticas sai (o resto, null)
			item.put("motivo", comPrevia ? transferencias.motivoDaConversa(conversaId, motivo) : transferencias.motivoSoRotulo(conversaId, motivo));
			item.put("desde", linha.get("desde"));
			item.put("alertas_enviados", linha.get("alertas_enviados"));
			// Spec 41 D1: o limite do número do item (10 se ele não tem config)
			item.put("alerta_sem_resposta_min",
					linha.get("limite_min") != null ? linha.get("limite_min") : LIMITE_ALERTA_PADRAO);
			item.put("ultima_mensagem", comPrevia ? transferencias.ultimaDoCliente(conversaId) : null);
			saida.add(item);
		}
		return saida;
	}
}
