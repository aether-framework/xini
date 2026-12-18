final IncludePathCheck check = XiniResolvers.checkIncludePath("conf\\db.xini");
return switch (check) {
    case IncludePathCheck.Accepted accepted -> accepted.request() + " portable=" + accepted.isPortable();
    case IncludePathCheck.Rejected rejected -> rejected.reason();
};
