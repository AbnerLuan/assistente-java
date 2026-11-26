package br.com.confirmia.assistente.golden;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import br.com.confirmia.assistente.golden.GoldenBase.Erro;

/** As rotas que os dois perfis têm (a base de contrato do PESSOAL é um subconjunto da do ATENDIMENTO). */
final class RotasComuns {

	private static final String INEX = GoldenBase.INEXISTENTE;

	private RotasComuns() {
	}

	static Map<String, String> gets() {
		var m = new TreeMap<String, String>();
		m.put("/", "/");
		m.put("/api/admins", "/api/admins");
		m.put("/api/agentes", "/api/agentes");
		m.put("/api/agentes/{id}", "/api/agentes/1");
		m.put("/api/agentes/{id}/conversas", "/api/agentes/1/conversas");
		m.put("/api/auditoria", "/api/auditoria");
		m.put("/api/equipe/clientes", "/api/equipe/clientes");
		m.put("/api/conversas", "/api/conversas");
		m.put("/api/conversas/{id}", "/api/conversas/1");
		m.put("/api/conversas/{id}/custos", "/api/conversas/1/custos");
		m.put("/api/conversas/{id}/fatos", "/api/conversas/1/fatos");
		m.put("/api/conversas/{id}/mensagens", "/api/conversas/1/mensagens");
		m.put("/api/conversas/{id}/perfil", "/api/conversas/1/perfil");
		m.put("/api/conversas/{id}/resumo", "/api/conversas/1/resumo");
		m.put("/api/custos", "/api/custos");
		m.put("/api/eu", "/api/eu");
		m.put("/api/logs", "/api/logs");
		m.put("/api/logs/origens", "/api/logs/origens");
		m.put("/api/numeros", "/api/numeros");
		m.put("/api/numeros/{id}/qr", "/api/numeros/1/qr");
		m.put("/api/numeros/{id}/status", "/api/numeros/1/status");
		m.put("/api/opcoes", "/api/opcoes");
		m.put("/api/servicos", "/api/servicos");
		m.put("/api/servicos/{id}", "/api/servicos/1");
		m.put("/api/status", "/api/status");
		m.put("/api/usuarios", "/api/usuarios");
		m.put("/api/usuarios/{id}", "/api/usuarios/1");
		return m;
	}

	/** Erros do corpo inválido (422) e do id inexistente (404) das rotas de escrita comuns. */
	static List<Erro> erros() {
		var l = new ArrayList<Erro>();
		l.add(new Erro("POST /api/admins", "422", "POST", "/api/admins", "{}"));
		l.add(new Erro("DELETE /api/admins/{jid}", "404", "DELETE", "/api/admins/5599999999999@s.whatsapp.net", null));
		l.add(new Erro("POST /api/agentes", "422", "POST", "/api/agentes", "{}"));
		l.add(new Erro("DELETE /api/agentes/{id}", "422", "DELETE", "/api/agentes/abc", null));
		l.add(new Erro("DELETE /api/agentes/{id}", "404", "DELETE", "/api/agentes/" + INEX, null));
		l.add(new Erro("GET /api/agentes/{id}", "404", "GET", "/api/agentes/" + INEX, null));
		l.add(new Erro("PUT /api/agentes/{id}", "422", "PUT", "/api/agentes/1", "{\"nome\":123}"));
		l.add(new Erro("PUT /api/agentes/{id}", "404", "PUT", "/api/agentes/" + INEX,
				"{\"nome\":\"X\",\"system_prompt\":\"p\",\"modelo\":\"m\"}"));
		l.add(new Erro("GET /api/agentes/{id}/conversas", "404", "GET", "/api/agentes/" + INEX + "/conversas", null));
		l.add(new Erro("POST /api/agentes/{id}/duplicar", "404", "POST", "/api/agentes/" + INEX + "/duplicar", null));
		l.add(new Erro("POST /api/auth/login", "422", "POST", "/api/auth/login", "{}"));
		l.add(new Erro("POST /api/auth/passe", "invalido", "POST", "/api/auth/passe", "{}"));
		l.add(new Erro("POST /api/auth/renovar", "invalido", "POST", "/api/auth/renovar", "{\"x\":1}"));
		l.add(new Erro("POST /api/auth/senha", "422", "POST", "/api/auth/senha", "{}"));
		l.add(new Erro("POST /api/conversas", "422", "POST", "/api/conversas", "{}"));
		l.add(new Erro("DELETE /api/conversas/{id}", "404", "DELETE", "/api/conversas/" + INEX, null));
		l.add(new Erro("GET /api/conversas/{id}", "404", "GET", "/api/conversas/" + INEX, null));
		l.add(new Erro("PUT /api/conversas/{id}", "422", "PUT", "/api/conversas/1", "{\"autorizada\":\"talvez\"}"));
		l.add(new Erro("PUT /api/conversas/{id}", "404", "PUT", "/api/conversas/" + INEX, "{}"));
		l.add(new Erro("GET /api/conversas/{id}/custos", "404", "GET", "/api/conversas/" + INEX + "/custos", null));
		l.add(new Erro("PUT /api/conversas/{id}/destino", "422", "PUT", "/api/conversas/1/destino", "{}"));
		l.add(new Erro("GET /api/conversas/{id}/fatos", "404", "GET", "/api/conversas/" + INEX + "/fatos", null));
		l.add(new Erro("POST /api/conversas/{id}/fatos", "422", "POST", "/api/conversas/1/fatos", "{}"));
		l.add(new Erro("DELETE /api/conversas/{id}/fatos/{fato_id}", "404", "DELETE", "/api/conversas/1/fatos/" + INEX, null));
		l.add(new Erro("POST /api/conversas/{id}/limpar", "404", "POST", "/api/conversas/" + INEX + "/limpar", null));
		l.add(new Erro("GET /api/conversas/{id}/mensagens", "404", "GET", "/api/conversas/" + INEX + "/mensagens", null));
		l.add(new Erro("GET /api/conversas/{id}/perfil", "404", "GET", "/api/conversas/" + INEX + "/perfil", null));
		l.add(new Erro("PUT /api/conversas/{id}/perfil", "422", "PUT", "/api/conversas/1/perfil", "{}"));
		l.add(new Erro("DELETE /api/conversas/{id}/resumo", "404", "DELETE", "/api/conversas/" + INEX + "/resumo", null));
		l.add(new Erro("GET /api/conversas/{id}/resumo", "404", "GET", "/api/conversas/" + INEX + "/resumo", null));
		l.add(new Erro("PUT /api/conversas/{id}/resumo", "422", "PUT", "/api/conversas/1/resumo", "{}"));
		l.add(new Erro("POST /api/numeros", "422", "POST", "/api/numeros", "{}"));
		l.add(new Erro("POST /api/numeros/conectar-novo", "422", "POST", "/api/numeros/conectar-novo", "{}"));
		l.add(new Erro("DELETE /api/numeros/{id}", "404", "DELETE", "/api/numeros/" + INEX, null));
		l.add(new Erro("PATCH /api/numeros/{id}", "422", "PATCH", "/api/numeros/1", "{\"apelido\":123}"));
		l.add(new Erro("PATCH /api/numeros/{id}", "404", "PATCH", "/api/numeros/" + INEX, "{\"apelido\":\"X\"}"));
		l.add(new Erro("POST /api/numeros/{id}/desconectar", "404", "POST", "/api/numeros/" + INEX + "/desconectar", null));
		l.add(new Erro("GET /api/numeros/{id}/qr", "404", "GET", "/api/numeros/" + INEX + "/qr", null));
		l.add(new Erro("POST /api/numeros/{id}/reconectar", "404", "POST", "/api/numeros/" + INEX + "/reconectar", null));
		l.add(new Erro("POST /api/numeros/{id}/sincronizar-webhook", "404", "POST", "/api/numeros/" + INEX + "/sincronizar-webhook", null));
		l.add(new Erro("GET /api/numeros/{id}/status", "404", "GET", "/api/numeros/" + INEX + "/status", null));
		l.add(new Erro("POST /api/servicos", "422", "POST", "/api/servicos", "{}"));
		l.add(new Erro("POST /api/servicos/testar", "422", "POST", "/api/servicos/testar", "{}"));
		l.add(new Erro("DELETE /api/servicos/{id}", "404", "DELETE", "/api/servicos/" + INEX, null));
		l.add(new Erro("GET /api/servicos/{id}", "404", "GET", "/api/servicos/" + INEX, null));
		l.add(new Erro("PUT /api/servicos/{id}", "422", "PUT", "/api/servicos/1", "{\"nome\":123}"));
		l.add(new Erro("PUT /api/servicos/{id}", "404", "PUT", "/api/servicos/" + INEX,
				"{\"nome\":\"X\",\"webhook_url\":\"http://127.0.0.1:1/x\"}"));
		l.add(new Erro("POST /api/servicos/{id}/testar", "404", "POST", "/api/servicos/" + INEX + "/testar", null));
		l.add(new Erro("POST /api/usuarios", "422", "POST", "/api/usuarios", "{}"));
		// as rotas da equipe (F4b): o dono do cenário é o membro dono; sem modo o corpo é inválido e acesso que não existe é 404
		l.add(new Erro("POST /api/equipe/clientes/{id}/acesso", "422", "POST", "/api/equipe/clientes/1/acesso", "{}"));
		l.add(new Erro("DELETE /api/equipe/acessos/{id}", "404", "DELETE", "/api/equipe/acessos/" + INEX, null));
		l.add(new Erro("DELETE /api/usuarios/{id}", "404", "DELETE", "/api/usuarios/" + INEX, null));
		l.add(new Erro("GET /api/usuarios/{id}", "404", "GET", "/api/usuarios/" + INEX, null));
		l.add(new Erro("PUT /api/usuarios/{id}", "422", "PUT", "/api/usuarios/1", "{\"nome\":123}"));
		l.add(new Erro("PUT /api/usuarios/{id}", "404", "PUT", "/api/usuarios/" + INEX, "{\"nome\":\"X\"}"));
		// A senha provisória é aleatória e o corpo {} é válido: só o id que não existe (404) e o id inválido (422)
		l.add(new Erro("POST /api/usuarios/{id}/senha", "404", "POST", "/api/usuarios/" + INEX + "/senha", "{}"));
		l.add(new Erro("POST /api/usuarios/{id}/senha", "422", "POST", "/api/usuarios/abc/senha", "{}"));
		return l;
	}

	static Map<String, String> excluidas() {
		var m = new TreeMap<String, String>();
		m.put("HEAD /", "x-compat: HEAD sem corpo");
		m.put("GET /admin", "x-compat: redirect 307 sem corpo para /admin/");
		m.put("HEAD /admin", "x-compat: HEAD sem corpo");
		m.put("GET /admin/{caminho}", "arquivo do painel (index.html do build), não é JSON");
		m.put("HEAD /admin/{caminho}", "x-compat: HEAD sem corpo");
		m.put("GET /api/logs/", "x-compat: redirect 307 sem corpo");
		m.put("GET /api/logs/origens/", "x-compat: redirect 307 sem corpo");
		m.put("GET /api/docs", "devolve markdown (arquivo de docs/), não JSON");
		m.put("GET /api/docs/integracao", "devolve markdown (arquivo de docs/), não JSON");
		m.put("POST /api/auth/passe/trocar", "troca de passe de uso único: depende de passe assinado pela Central, sem 4xx de corpo (só 200)");
		m.put("POST /webhook", "sempre 200 {\"ok\":true} para a Evolution; coberto pelos testes do webhook");
		m.put("POST /webhook/evolution/{instancia}/{token}", "sempre 200 {\"ok\":true} para a Evolution; coberto pelos testes do webhook");
		return m;
	}
}
