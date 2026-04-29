package com.example.oktasync;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;

/**
 * Servlet to control per-app polling service (start/stop)
 * URL: /polling-control
 */
@WebServlet("/polling-control")
public class PollingControlServlet extends HttpServlet {
    
    /**
     * Handle POST request - start or stop polling for all or specific apps
     */
    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) 
            throws ServletException, IOException {
        
        String action = request.getParameter("action");
        String appIdParam = request.getParameter("app_id");
        
        try {
            PerAppPollingManager pollingMgr = PerAppPollingManager.getInstance();
            ApplicationManager appMgr = new ApplicationManager();
            
            if ("start_all".equals(action)) {
                System.out.println("[INFO] User requested to start polling for all applications");
                List<ApplicationManager.Application> apps = appMgr.getActiveApplications();
                int started = 0;
                for (ApplicationManager.Application app : apps) {
                    if (!pollingMgr.isPollingActive(app.id)) {
                        pollingMgr.startPollingForApp(app.id);
                        started++;
                    }
                }
                System.out.println("[INFO] Started polling for " + started + " application(s)");
                response.sendRedirect("/oktasync/?message=polling_started");
                
            } else if ("stop_all".equals(action)) {
                System.out.println("[INFO] User requested to stop polling for all applications");
                List<ApplicationManager.Application> apps = appMgr.getActiveApplications();
                int stopped = 0;
                for (ApplicationManager.Application app : apps) {
                    if (pollingMgr.isPollingActive(app.id)) {
                        pollingMgr.stopPollingForApp(app.id);
                        stopped++;
                    }
                }
                System.out.println("[INFO] Stopped polling for " + stopped + " application(s)");
                response.sendRedirect("/oktasync/?message=polling_stopped");
                
            } else if ("start".equals(action) && appIdParam != null) {
                int appId = Integer.parseInt(appIdParam);
                if (!pollingMgr.isPollingActive(appId)) {
                    pollingMgr.startPollingForApp(appId);
                    System.out.println("[INFO] Started polling for app " + appId);
                    response.sendRedirect("/oktasync/?message=polling_started");
                } else {
                    response.sendRedirect("/oktasync/?message=already_running");
                }
                
            } else if ("stop".equals(action) && appIdParam != null) {
                int appId = Integer.parseInt(appIdParam);
                if (pollingMgr.isPollingActive(appId)) {
                    pollingMgr.stopPollingForApp(appId);
                    System.out.println("[INFO] Stopped polling for app " + appId);
                    response.sendRedirect("/oktasync/?message=polling_stopped");
                } else {
                    response.sendRedirect("/oktasync/?message=already_stopped");
                }
                
            } else {
                response.sendRedirect("/oktasync/?message=invalid_action");
            }
            
        } catch (Exception e) {
            System.err.println("[ERROR] Error controlling polling: " + e.getMessage());
            e.printStackTrace();
            response.sendRedirect("/oktasync/?message=error");
        }
    }
    
    /**
     * Handle GET request - redirect to home
     */
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) 
            throws ServletException, IOException {
        response.sendRedirect("/oktasync/");
    }
}